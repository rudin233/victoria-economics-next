package com.bbmurloc.victoriaeconomics.persistence.sqlite;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.sqlite.SQLiteErrorCode;
import org.sqlite.SQLiteException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SqliteDatabaseTest {
    @TempDir
    Path directory;

    @Test
    void createsWorldFileAndVerifiesConnectionPragmas() throws Exception {
        Path file = directory.resolve("world space").resolve("database.sqlite");
        var writer = new AtomicReference<Connection>();
        var database = SqliteDatabase.open(file, SqliteFixtures.schema(), path -> {
            var connection = SqliteConnections.open(path, false, false);
            writer.set(connection);
            return connection;
        });
        try (database) {
            assertThat(file).isRegularFile();
            assertThat(get(database.submit(() -> pragmas(writer.get()))))
                    .containsExactly("wal", "2", "1", "5000", "0");
            try (var readOnly = SqliteConnections.open(file, true, true)) {
                assertThat(readOnly.isReadOnly()).isTrue();
                assertThat(pragmas(readOnly)).containsExactly("wal", "2", "1", "5000", "1");
                assertThatThrownBy(() -> SqliteConnections.execute(readOnly, "DELETE FROM fixture_owner"))
                        .isInstanceOf(SQLException.class);
            }
        }
        database.close();
        assertThat(writer.get().isClosed()).isTrue();
        assertThatThrownBy(() -> database.submit(() -> 1)).isInstanceOf(RejectedExecutionException.class);
    }

    @Test
    void commitsMultipleRepositoryOperationsTogether() throws Exception {
        try (var db = open()) {
            int changed = get(write(db, () -> {
                SqliteFixtures.insertOwner(db, 1, "one");
                assertThat(db.currentWrite().query("SELECT id FROM fixture_owner", rows -> rows.getInt(1)))
                        .containsExactly(1);
                return insertEntry(db, 1);
            }));
            assertThat(changed).isEqualTo(1);
            assertThat(owners(db)).containsExactly(1);
            assertThat(entries(db)).containsExactly(1);
        }
    }

    @Test
    void rollsBackConstraintRuntimeAndErrorFailures() throws Exception {
        try (var db = open()) {
            assertThatThrownBy(() -> get(write(db, () -> {
                SqliteFixtures.insertOwner(db, 1, "one");
                return insertEntry(db, 999);
            }))).hasCauseInstanceOf(SqliteFailure.class);
            assertThatThrownBy(() -> get(write(db, () -> {
                SqliteFixtures.insertOwner(db, 2, "duplicate");
                SqliteFixtures.insertOwner(db, 3, "duplicate");
                return null;
            }))).hasCauseInstanceOf(SqliteFailure.class);
            assertThatThrownBy(() -> get(write(db, () -> {
                SqliteFixtures.insertOwner(db, 4, "runtime");
                throw new IllegalArgumentException("reject");
            }))).hasCauseInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> get(write(db, () -> {
                SqliteFixtures.insertOwner(db, 5, "error");
                throw new AssertionError("abort");
            }))).hasCauseInstanceOf(AssertionError.class);
            assertThat(owners(db)).isEmpty();
            assertThat(entries(db)).isEmpty();
            addOwner(db, 6);
            assertThat(owners(db)).containsExactly(6);
        }
    }

    @Test
    void rejectsWrongThreadNestedTransactionsAndExpiredScopes() throws Exception {
        try (var db = open()) {
            assertThatThrownBy(() -> db.inTransaction(() -> 1)).isInstanceOf(IllegalStateException.class);
            SqliteUnitOfWork escaped = get(write(db, () -> {
                assertThatThrownBy(() -> db.inTransaction(() -> 1)).isInstanceOf(IllegalStateException.class);
                assertThatThrownBy(() -> db.read(scope -> null)).isInstanceOf(IllegalStateException.class);
                var scope = db.currentWrite();
                try (var otherThread = Executors.newSingleThreadExecutor()) {
                    assertThatThrownBy(() -> get(otherThread.submit(() -> scope.update("DELETE FROM fixture_owner"))))
                            .hasCauseInstanceOf(IllegalStateException.class);
                }
                SqliteFixtures.insertOwner(db, 1, "one");
                assertThatThrownBy(() -> scope.update("COMMIT")).isInstanceOf(IllegalArgumentException.class);
                return scope;
            }));
            get(db.submit(() -> {
                assertThatThrownBy(() -> escaped.update("DELETE FROM fixture_owner")).isInstanceOf(IllegalStateException.class);
                assertThatThrownBy(db::currentWrite).isInstanceOf(IllegalStateException.class);
                return null;
            }));
            db.read(scope -> {
                assertThatThrownBy(() -> scope.update("DELETE FROM fixture_owner")).isInstanceOf(IllegalStateException.class);
                return null;
            });
            SqliteUnitOfWork expiredReader = db.read(scope -> scope);
            assertThatThrownBy(() -> expiredReader.query("SELECT 1", rows -> rows.getInt(1)))
                    .isInstanceOf(IllegalStateException.class);
            assertThat(owners(db)).containsExactly(1);
        }
    }

    @Test
    void preservesReadSnapshotWhileWriterCommitsAndReleasesReaders() throws Exception {
        try (var db = open()) {
            addOwner(db, 1);
            db.read(scope -> {
                assertThat(ownerIds(scope)).containsExactly(1);
                try {
                    addOwner(db, 2);
                } catch (Exception failure) {
                    throw new AssertionError(failure);
                }
                assertThat(ownerIds(scope)).containsExactly(1);
                return null;
            });
            assertThat(owners(db)).containsExactly(1, 2);
            assertThatThrownBy(() -> db.read(scope -> { throw new IllegalStateException("query failure"); }))
                    .isInstanceOf(IllegalStateException.class);
            try (var connection = SqliteConnections.open(directory.resolve("db.sqlite"), false, false);
                    var statement = connection.createStatement();
                    var status = statement.executeQuery("PRAGMA wal_checkpoint(TRUNCATE)")) {
                assertThat(status.next()).isTrue();
                assertThat(status.getInt(1)).isZero();
            }
        }
    }

    @Test
    void busyWriterTimesOutWithoutRunningCallbackOrLosingData() throws Exception {
        try (var db = open();
                var contender = SqliteConnections.open(directory.resolve("db.sqlite"), false, false)) {
            SqliteConnections.execute(contender, "BEGIN IMMEDIATE");
            var invoked = new AtomicBoolean();
            assertThatThrownBy(() -> get(write(db, () -> invoked.getAndSet(true))))
                    .hasCauseInstanceOf(SqliteFailure.class)
                    .hasRootCauseInstanceOf(SQLiteException.class)
                    .satisfies(failure -> assertThat(((SQLiteException) failure.getCause().getCause()).getResultCode())
                            .isEqualTo(SQLiteErrorCode.SQLITE_BUSY));
            assertThat(invoked).isFalse();
            SqliteConnections.execute(contender, "ROLLBACK");
            addOwner(db, 1);
            assertThat(owners(db)).containsExactly(1);
        }
    }

    @Test
    void connectionFailurePreservesExistingDatabase() throws Exception {
        Path file = directory.resolve("db.sqlite");
        try (var db = open()) {
            addOwner(db, 1);
        }
        byte[] before = Files.readAllBytes(file);
        assertThatThrownBy(() -> SqliteDatabase.open(file, SqliteFixtures.schema(), path -> {
            throw new SQLException("injected connection failure");
        })).hasRootCauseMessage("injected connection failure");
        assertThat(Files.readAllBytes(file)).isEqualTo(before);
        try (var db = open()) {
            assertThat(owners(db)).containsExactly(1);
        }
    }

    @Test
    void limitsConcurrentReadConnectionsAndReleasesSlots() throws Exception {
        var opened = new CountDownLatch(4);
        var release = new CountDownLatch(1);
        try (var db = open(); var threads = Executors.newFixedThreadPool(4)) {
            var reads = new java.util.ArrayList<Future<List<Integer>>>();
            try {
                for (int i = 0; i < 4; i++) {
                    reads.add(threads.submit(() -> db.read(scope -> {
                        opened.countDown();
                        await(release);
                        return ownerIds(scope);
                    })));
                }
                await(opened);
                assertThatThrownBy(() -> owners(db)).isInstanceOf(RejectedExecutionException.class);
                addOwner(db, 1);
            } finally {
                release.countDown();
            }
            for (var result : reads) {
                assertThat(get(result)).containsExactly(1);
            }
            assertThat(owners(db)).containsExactly(1);
        }
    }

    @Test
    void preservesCompatibleDataAndRejectsDefinitionAndCatalogChanges() throws Exception {
        Path file = directory.resolve("db.sqlite");
        try (var db = open()) {
            addOwner(db, 1);
        }
        try (var db = open()) {
            assertThat(owners(db)).containsExactly(1);
        }
        assertThatThrownBy(() -> SqliteDatabase.open(file))
                .isInstanceOfSatisfying(SqliteFailure.class, failure ->
                        assertThat(failure.kind()).isEqualTo(SqliteFailure.Kind.SCHEMA_MISMATCH));
        try (var connection = SqliteConnections.open(file, false, false)) {
            SqliteConnections.execute(connection, "CREATE TABLE unexpected(value INTEGER)");
        }
        assertThatThrownBy(this::open)
                .isInstanceOfSatisfying(SqliteFailure.class, failure ->
                        assertThat(failure.kind()).isEqualTo(SqliteFailure.Kind.SCHEMA_MISMATCH));
        try (var connection = SqliteConnections.open(file, true, true);
                var statement = connection.createStatement();
                var rows = statement.executeQuery("SELECT id FROM fixture_owner")) {
            assertThat(rows.next()).isTrue();
            assertThat(rows.getInt(1)).isEqualTo(1);
        }
    }

    @Test
    void refusesCorruptionAndRollsBackFailedInitializationWithoutRebuilding() throws Exception {
        Path corrupt = directory.resolve("corrupt.sqlite");
        Files.writeString(corrupt, "not a database");
        assertThatThrownBy(() -> SqliteDatabase.open(corrupt)).isInstanceOf(SqliteFailure.class);
        assertThat(Files.readString(corrupt)).isEqualTo("not a database");
        Path orphan = directory.resolve("orphan.sqlite");
        Files.writeString(directory.resolve("orphan.sqlite-wal"), "preserve");
        assertThatThrownBy(() -> SqliteDatabase.open(orphan)).hasCauseInstanceOf(IOException.class);
        assertThat(orphan).doesNotExist();
        Path fresh = directory.resolve("failed.sqlite");
        var connection = new AtomicReference<Connection>();
        assertThatThrownBy(() -> SqliteDatabase.open(fresh,
                SqliteSchema.load(SqliteFixtures.OWNER, "/db/schema/fixtures/invalid.sql"), file -> {
                    var writer = SqliteConnections.open(file, false, false);
                    connection.set(writer);
                    return writer;
                })).isInstanceOf(SqliteFailure.class);
        assertThat(connection.get().isClosed()).isTrue();
        try (var reader = SqliteConnections.open(fresh, true, true);
                var statement = reader.createStatement();
                var rows = statement.executeQuery("SELECT count(*) FROM sqlite_schema")) {
            assertThat(rows.next()).isTrue();
            assertThat(rows.getInt(1)).isZero();
        }
        assertThatThrownBy(() -> SqliteDatabase.open(fresh)).isInstanceOf(SqliteFailure.class);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void abruptChildRestartPreservesOnlyCommittedRows(boolean committedBeforeHalt) throws Exception {
        Path file = directory.resolve("db.sqlite");
        try (var db = open()) {
            addOwner(db, 1);
        }
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        Path log = directory.resolve("crash-probe.log");
        Process probe = new ProcessBuilder(java, "-cp", System.getProperty("ve.sqlite.testClasspath"),
                SqliteCrashProbe.class.getName(), file.toString(), Boolean.toString(committedBeforeHalt))
                .redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try {
            assertThat(probe.waitFor(20, TimeUnit.SECONDS)).isTrue();
            assertThat(probe.exitValue()).withFailMessage(Files.readString(log)).isEqualTo(47);
        } finally {
            if (probe.isAlive()) {
                probe.destroyForcibly().waitFor(5, TimeUnit.SECONDS);
            }
        }
        try (var reopened = open()) {
            assertThat(owners(reopened)).isEqualTo(committedBeforeHalt ? List.of(1, 2) : List.of(1));
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void commitFailureQuarantinesWriterAndRequiresInspectingPersistedResult(boolean committed) throws Exception {
        Path file = directory.resolve("db.sqlite");
        var armed = new AtomicBoolean();
        AtomicInteger operations = new AtomicInteger();
        try (var db = SqliteDatabase.open(file, SqliteFixtures.schema(), path ->
                faulting(SqliteConnections.open(path, false, false), armed, "COMMIT", committed, false))) {
            armed.set(true);
            assertThatThrownBy(() -> get(write(db, () -> {
                operations.incrementAndGet();
                SqliteFixtures.insertOwner(db, 1, "one");
                return "success must not escape";
            }))).hasCauseInstanceOf(SqliteFailure.class).satisfies(failure ->
                    assertThat(((SqliteFailure) failure.getCause()).kind()).isEqualTo(SqliteFailure.Kind.UNKNOWN_COMMIT));
            assertThatThrownBy(() -> db.submit(() -> operations.incrementAndGet()))
                    .isInstanceOfSatisfying(SqliteFailure.class, failure ->
                            assertThat(failure.kind()).isEqualTo(SqliteFailure.Kind.UNSAFE_CONNECTION));
            assertThat(operations.get()).isEqualTo(1);
        }
        assertThatThrownBy(this::open).isInstanceOfSatisfying(SqliteFailure.class, failure ->
                assertThat(failure.kind()).isEqualTo(SqliteFailure.Kind.UNSAFE_CONNECTION));
        try (var reader = SqliteConnections.open(file, true, true)) {
            assertThat(ownerIds(new SqliteUnitOfWork(reader, true))).isEqualTo(committed ? List.of(1) : List.of());
        }
        Files.delete(SqliteDatabase.quarantineMarker(file));
        try (var db = open()) {
            assertThat(owners(db)).isEqualTo(committed ? List.of(1) : List.of());
        }
    }

    @Test
    void preservesOriginalFailureWithRollbackAndCloseFailuresSuppressed() throws Exception {
        Path file = directory.resolve("db.sqlite");
        var armed = new AtomicBoolean();
        try (var db = SqliteDatabase.open(file, SqliteFixtures.schema(), path ->
                faulting(SqliteConnections.open(path, false, false), armed, "ROLLBACK", false, true))) {
            armed.set(true);
            var original = new IllegalArgumentException("business rejection");
            assertThatThrownBy(() -> get(write(db, () -> {
                SqliteFixtures.insertOwner(db, 1, "one");
                throw original;
            }))).hasCause(original);
            assertThat(original.getSuppressed()).extracting(Throwable::getMessage)
                    .containsExactly("injected ROLLBACK failure", "injected close failure");
            assertThatThrownBy(() -> owners(db)).isInstanceOf(SqliteFailure.class);
        }
        assertThat(SqliteDatabase.quarantineMarker(file)).isRegularFile();
        try (var reader = SqliteConnections.open(file, true, true)) {
            assertThat(ownerIds(new SqliteUnitOfWork(reader, true))).isEmpty();
        }
        Files.delete(SqliteDatabase.quarantineMarker(file));
        try (var db = open()) {
            assertThat(owners(db)).isEmpty();
        }
    }

    @Test
    void backsUpCommittedWalDataAndRestoresToNewPath() throws Exception {
        Path backup = directory.resolve("snapshot's.sqlite");
        Path target = directory.resolve("restored.sqlite");
        try (var db = open()) {
            addOwner(db, 1);
            get(write(db, () -> insertEntry(db, 1)));
            assertThat(get(db.backup(backup))).isEqualTo(backup);
            addOwner(db, 2);
            assertThatThrownBy(() -> get(db.backup(backup))).hasCauseInstanceOf(SqliteFailure.class);
            assertThatThrownBy(() -> SqliteDatabase.restore(backup, directory.resolve("db.sqlite"), SqliteFixtures.schema()))
                    .isInstanceOf(SqliteFailure.class);
            assertThat(owners(db)).containsExactly(1, 2);
        }
        assertThat(SqliteDatabase.restore(backup, target, SqliteFixtures.schema())).isEqualTo(target);
        try (var restored = SqliteFixtures.open(target)) {
            assertThat(owners(restored)).containsExactly(1);
            assertThat(entries(restored)).containsExactly(1);
        }
        assertThat(backup).isRegularFile();
    }

    @Test
    void rejectsBackupWithForeignKeyViolation() throws Exception {
        Path file = directory.resolve("db.sqlite");
        try (var db = open()) {
            addOwner(db, 1);
        }
        try (var editor = SqliteConnections.open(file, false, false)) {
            SqliteConnections.execute(editor, "PRAGMA foreign_keys=OFF");
            SqliteConnections.execute(editor, "INSERT INTO fixture_entry VALUES (1, 2, 1)");
        }
        Path target = directory.resolve("invalid-restore.sqlite");
        assertThatThrownBy(() -> SqliteDatabase.restore(file, target, SqliteFixtures.schema()))
                .hasRootCauseMessage("SQLite foreign key check failed");
        assertThat(target).doesNotExist();
    }

    @Test
    void boundsQueueAndDrainsAcceptedWritesBeforeShutdown() throws Exception {
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try (var db = open(); var closer = Executors.newSingleThreadExecutor()) {
            Future<?> active = db.submit(() -> {
                started.countDown();
                await(release);
                return null;
            });
            try {
                await(started);
                Future<?> queued = write(db, () -> {
                    SqliteFixtures.insertOwner(db, 1, "queued");
                    return null;
                });
                for (int i = 1; i < 64; i++) {
                    db.submit(() -> null);
                }
                assertThatThrownBy(() -> db.submit(() -> null)).isInstanceOf(RejectedExecutionException.class);
                Future<?> closing = closer.submit(db::close);
                release.countDown();
                get(active);
                get(queued);
                get(closing);
                assertThatThrownBy(() -> owners(db)).isInstanceOf(RejectedExecutionException.class);
            } finally {
                release.countDown();
            }
        }
        try (var reopened = open()) {
            assertThat(owners(reopened)).containsExactly(1);
        }
    }

    private SqliteDatabase open() {
        return SqliteFixtures.open(directory.resolve("db.sqlite"));
    }

    private static List<String> pragmas(Connection connection) {
        try (var statement = connection.createStatement()) {
            var values = new java.util.ArrayList<String>();
            for (String pragma : List.of("journal_mode", "synchronous", "foreign_keys", "busy_timeout", "query_only")) {
                try (var rows = statement.executeQuery("PRAGMA " + pragma)) {
                    rows.next();
                    values.add(rows.getString(1));
                }
            }
            return values;
        } catch (SQLException failure) {
            throw new AssertionError(failure);
        }
    }

    private static Connection faulting(Connection connection, AtomicBoolean armed, String command,
            boolean executeFirst, boolean failFirstClose) {
        var failClose = new AtomicBoolean(failFirstClose);
        return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[]{Connection.class},
                (proxy, method, args) -> {
                    if (armed.get() && method.getName().equals("close") && failClose.getAndSet(false)) {
                        throw new SQLException("injected close failure");
                    }
                    Object value = invoke(connection, method, args);
                    if (!method.getName().equals("createStatement")) {
                        return value;
                    }
                    return Proxy.newProxyInstance(Statement.class.getClassLoader(), new Class<?>[]{Statement.class},
                            (ignored, call, parameters) -> {
                                if (armed.get() && call.getName().equals("execute") && command.equals(parameters[0])) {
                                    if (executeFirst) {
                                        invoke(value, call, parameters);
                                    }
                                    throw new SQLException("injected " + command + " failure");
                                }
                                return invoke(value, call, parameters);
                            });
                });
    }

    private static Object invoke(Object receiver, Method method, Object[] args) throws Throwable {
        try {
            return method.invoke(receiver, args);
        } catch (InvocationTargetException failure) {
            throw failure.getCause();
        }
    }

    private static <T> Future<T> write(SqliteDatabase database, Supplier<T> operation) {
        return database.submit(() -> database.inTransaction(operation));
    }

    private static <T> T get(Future<T> future) throws Exception {
        return future.get(10, TimeUnit.SECONDS);
    }

    private static void await(CountDownLatch latch) {
        try {
            assertThat(latch.await(10, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new AssertionError(failure);
        }
    }

    private static void addOwner(SqliteDatabase db, int id) throws Exception {
        get(write(db, () -> {
            SqliteFixtures.insertOwner(db, id, "owner-" + id);
            return null;
        }));
    }

    private static int insertEntry(SqliteDatabase db, int owner) {
        return db.currentWrite().update("INSERT INTO fixture_entry VALUES (?, ?, ?)", 1, owner, 7);
    }

    private static List<Integer> owners(SqliteDatabase db) {
        return db.read(SqliteDatabaseTest::ownerIds);
    }

    private static List<Integer> ownerIds(SqliteUnitOfWork scope) {
        return scope.query("SELECT id FROM fixture_owner ORDER BY id", rows -> rows.getInt(1));
    }

    private static List<Integer> entries(SqliteDatabase db) {
        return db.read(scope -> scope.query("SELECT id FROM fixture_entry ORDER BY id", rows -> rows.getInt(1)));
    }
}

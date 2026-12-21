package com.bbmurloc.victoriaeconomics.persistence.sqlite;

import com.bbmurloc.victoriaeconomics.transaction.TransactionRunner;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;
import java.util.function.Supplier;

public final class SqliteDatabase implements TransactionRunner, AutoCloseable {
    private static final int QUERY_LIMIT = 4;
    private static final int QUEUE_LIMIT = 64;
    private static final int LIFECYCLE_TIMEOUT_SECONDS = 30;

    private final Path path;
    private final SqliteSchema schema;
    private final Semaphore readers = new Semaphore(QUERY_LIMIT);
    private final ThreadLocal<Boolean> reading = new ThreadLocal<>();
    private final ThreadPoolExecutor executor = new ThreadPoolExecutor(
            1, 1, 0, TimeUnit.SECONDS, new ArrayBlockingQueue<>(QUEUE_LIMIT + 1),
            Thread.ofPlatform().name("ve-sqlite-writer").daemon(true).factory());
    private volatile Thread owner;
    private volatile SqliteTransactions transactions;
    private Future<?> shutdown;

    private SqliteDatabase(Path path, SqliteSchema schema) {
        this.path = path.toAbsolutePath().normalize();
        this.schema = schema;
    }

    /** Same M1 database and transaction manager, with an opt-in schema fingerprint for isolated worlds. */
    public static SqliteDatabase openPrototype(Path path) {
        var schema = SqliteSchema.current("/db/schema/prototype/region.sql", "/db/schema/prototype/company.sql",
                "/db/schema/prototype/share.sql", "/db/schema/prototype/batch.sql", "/db/schema/prototype/active.sql", "/db/schema/prototype/machine.sql",
                "/db/schema/prototype/local.sql", "/db/schema/prototype/shipment.sql",
                "/db/schema/prototype/orders.sql", "/db/schema/prototype/fills.sql", "/db/schema/prototype/operations.sql",
                "/db/schema/prototype/demand.sql",
                "/db/schema/prototype/retired.sql",
                "/db/schema/prototype/proposal.sql",
                "/db/schema/prototype/moves.sql", "/db/schema/prototype/labour.sql", "/db/schema/prototype/paid.sql", "/db/schema/prototype/money.sql",
                "/db/schema/prototype/goods.sql",
                "/db/schema/prototype/trade.sql",
                "/db/schema/prototype/inputs.sql", "/db/schema/prototype/votes.sql",
                "/db/schema/prototype/quote.sql",
                "/db/schema/prototype/board.sql",
                "/db/schema/prototype/cell.sql",
                "/db/schema/prototype/edge.sql",
                "/db/schema/prototype/discovery.sql",
                "/db/schema/prototype/sale.sql",
                "/db/schema/prototype/bid.sql",
                "/db/schema/prototype/reveal.sql",
                "/db/schema/prototype/p18_ore.sql",
                "/db/schema/prototype/p19_project.sql",
                "/db/schema/prototype/p19_pack.sql",
                "/db/schema/prototype/p20_route.sql",
                "/db/schema/prototype/p21_plan.sql",
                "/db/schema/prototype/p21_link.sql",
                "/db/schema/prototype/p22_lot.sql",
                "/db/schema/prototype/arrow.sql");
        return open(path, schema, file -> SqliteConnections.open(file, false, false));
    }

    public static SqliteDatabase open(Path path) {
        return open(path, SqliteSchema.current(), file -> SqliteConnections.open(file, false, false));
    }

    static SqliteDatabase open(Path path, SqliteSchema schema, WriterFactory factory) {
        var database = new SqliteDatabase(path, schema);
        Future<?> startup = database.executor.submit(() -> {
            database.initialize(factory);
            return null;
        });
        try {
            await(startup, "SQLite startup");
            return database;
        } catch (RuntimeException | Error failure) {
            database.scheduleShutdown();
            throw failure;
        }
    }

    private void initialize(WriterFactory factory) throws IOException, SQLException {
        owner = Thread.currentThread();
        Files.createDirectories(path.getParent());
        if (!Files.notExists(quarantineMarker(path), LinkOption.NOFOLLOW_LINKS)) {
            throw new SqliteFailure(SqliteFailure.Kind.UNSAFE_CONNECTION,
                    "SQLite quarantine marker must be resolved offline: " + quarantineMarker(path), null);
        }
        boolean fresh = false;
        if (Files.notExists(path, LinkOption.NOFOLLOW_LINKS)) {
            SqliteSnapshots.requireNoSidecars(path);
            try {
                Files.createFile(path);
                fresh = true;
            } catch (FileAlreadyExistsException raced) {
                // Another creator won the race. Treat the path as an existing database.
            }
        }
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("SQLite path is not a regular file: " + path);
        }
        Connection connection = factory.open(path);
        try {
            var writer = new SqliteTransactions(connection, this::recordQuarantine);
            if (!fresh) {
                schema.validate(connection);
            }
            SqliteConnections.enableWal(connection);
            if (fresh) {
                writer.run(() -> {
                    try {
                        schema.initialize(connection);
                        return null;
                    } catch (SQLException failure) {
                        throw SqliteUnitOfWork.sqlFailure(failure);
                    }
                });
            }
            transactions = writer;
        } catch (SQLException | RuntimeException | Error failure) {
            try {
                connection.close();
            } catch (SQLException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }

    static Path quarantineMarker(Path file) {
        return file.resolveSibling(file.getFileName() + ".quarantined");
    }

    private void recordQuarantine(Throwable failure) {
        try {
            Files.writeString(quarantineMarker(path),
                    "SQLite write outcome or connection state requires offline investigation.\n",
                    StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE, StandardOpenOption.SYNC);
        } catch (FileAlreadyExistsException alreadyQuarantined) {
            // Preserve the existing recovery marker.
        } catch (IOException | RuntimeException markerFailure) {
            failure.addSuppressed(markerFailure);
        }
    }

    /** Schedules work on the economic writer. The operation chooses its transaction boundary. */
    public synchronized <T> Future<T> submit(Supplier<T> operation) {
        Objects.requireNonNull(operation);
        if (Thread.currentThread() == owner) {
            throw new IllegalStateException("The SQLite writer cannot submit work to itself");
        }
        requireAvailable();
        // Leave a slot for the close task even when the command queue is full.
        if (executor.getQueue().remainingCapacity() <= 1) {
            throw new RejectedExecutionException("SQLite command queue is full");
        }
        return executor.submit(() -> {
            transactions.idleConnection();
            return operation.get();
        });
    }

    @Override
    public <T> T inTransaction(Supplier<T> operation) {
        Objects.requireNonNull(operation);
        return transactions.run(operation);
    }

    /** Enqueues the runtime's single pump from its signal thread, reserving space for shutdown. */
    public synchronized void dispatchEconomicPump(Runnable pump) {
        Objects.requireNonNull(pump);
        if (Thread.currentThread() == owner) {
            throw new IllegalStateException("The SQLite writer cannot submit work to itself");
        }
        requireAvailable();
        if (executor.getQueue().remainingCapacity() <= 1) {
            throw new RejectedExecutionException("SQLite command queue is full");
        }
        executor.execute(pump);
    }

    SqliteUnitOfWork currentWrite() {
        return transactions.current();
    }

    <T> T read(Function<SqliteUnitOfWork, T> query) {
        Objects.requireNonNull(query);
        if (Thread.currentThread() == owner || reading.get() != null) {
            throw new IllegalStateException("Read snapshots require a separate, non-nested query scope");
        }
        synchronized (this) {
            requireAvailable();
            if (!readers.tryAcquire()) {
                throw new RejectedExecutionException("SQLite query concurrency limit reached");
            }
        }
        reading.set(Boolean.TRUE);
        try (var connection = SqliteConnections.open(path, true, true)) {
            SqliteConnections.execute(connection, "BEGIN");
            var scope = new SqliteUnitOfWork(connection, true);
            try {
                return query.apply(scope);
            } finally {
                scope.expire();
                // Closing the read-only connection ends the snapshot, also on callback failure.
            }
        } catch (SQLException failure) {
            throw SqliteUnitOfWork.sqlFailure(failure);
        } finally {
            reading.remove();
            readers.release();
        }
    }

    public Future<Path> backup(Path target) {
        return submit(() -> {
            try {
                return SqliteSnapshots.create(transactions.idleConnection(), target, schema);
            } catch (IOException | SQLException failure) {
                throw new SqliteFailure(SqliteFailure.Kind.SQL, "SQLite backup failed", failure);
            }
        });
    }

    /** Offline recovery into a new file. Both the backup and the old database stay in place. */
    public static Path restore(Path backup, Path target) {
        return restore(backup, target, SqliteSchema.current());
    }

    static Path restore(Path backup, Path target, SqliteSchema schema) {
        Path source = backup.toAbsolutePath().normalize();
        try {
            SqliteSnapshots.requireNoSidecars(source);
            try (var connection = SqliteConnections.open(source, true, false)) {
                schema.validate(connection);
                return SqliteSnapshots.create(connection, target, schema);
            }
        } catch (IOException | SQLException failure) {
            throw new SqliteFailure(SqliteFailure.Kind.SQL, "SQLite recovery failed", failure);
        }
    }

    @Override
    public void close() {
        if (Thread.currentThread() == owner || reading.get() != null) {
            throw new IllegalStateException("SQLite cannot close from inside a database callback");
        }
        await(scheduleShutdown(), "SQLite shutdown");
    }

    private synchronized Future<?> scheduleShutdown() {
        if (shutdown == null) {
            shutdown = executor.submit(() -> {
                if (transactions != null) {
                    try (var writer = transactions) {
                        if (!readers.tryAcquire(QUERY_LIMIT, LIFECYCLE_TIMEOUT_SECONDS / 2, TimeUnit.SECONDS)) {
                            throw new SqliteFailure(SqliteFailure.Kind.LIFECYCLE, "SQLite readers did not drain in time", null);
                        }
                    } catch (InterruptedException failure) {
                        Thread.currentThread().interrupt();
                        throw new SqliteFailure(SqliteFailure.Kind.LIFECYCLE, "SQLite shutdown was interrupted", failure);
                    }
                }
                return null;
            });
            executor.shutdown();
        }
        return shutdown;
    }

    private void requireAvailable() {
        if (shutdown != null) {
            throw new RejectedExecutionException("SQLite database is closing or closed");
        }
        if (transactions.isQuarantined()) {
            throw new SqliteFailure(SqliteFailure.Kind.UNSAFE_CONNECTION, "SQLite requires offline investigation before reopening", null);
        }
    }

    private static void await(Future<?> operation, String action) {
        try {
            operation.get(LIFECYCLE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new SqliteFailure(SqliteFailure.Kind.LIFECYCLE, action + " interrupted", failure);
        } catch (TimeoutException failure) {
            throw new SqliteFailure(SqliteFailure.Kind.LIFECYCLE, action + " timed out", failure);
        } catch (ExecutionException failure) {
            if (failure.getCause() instanceof RuntimeException runtime) {
                throw runtime;
            }
            if (failure.getCause() instanceof Error error) {
                throw error;
            }
            throw new SqliteFailure(SqliteFailure.Kind.LIFECYCLE, action + " failed", failure.getCause());
        }
    }

    @FunctionalInterface
    interface WriterFactory {
        Connection open(Path path) throws SQLException;
    }
}

package com.bbmurloc.victoriaeconomics.persistence.sqlite;

import com.bbmurloc.victoriaeconomics.time.EconomicCalendar;
import com.bbmurloc.victoriaeconomics.time.EconomicCrashProbe;
import com.bbmurloc.victoriaeconomics.time.EconomicDuration;
import com.bbmurloc.victoriaeconomics.time.EconomicRuntime;
import com.bbmurloc.victoriaeconomics.time.EconomicSchedule;
import com.bbmurloc.victoriaeconomics.time.EconomicScheduler;
import com.bbmurloc.victoriaeconomics.time.EconomicTime;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.*;

class EconomicRuntimeTest {
    private static final EconomicRuntime.Options MANUAL = new EconomicRuntime.Options(2, 1, 0, 60_000, 1000, 500);
    @TempDir Path directory;

    @Test
    void previousCalendarIsRejectedWithoutReinterpretingTheLedger() throws Exception {
        Path path = directory.resolve("calendar-v1.sqlite");
        try (var database = SqliteDatabase.open(path);
                var clock = runtime(database, EconomicCrashProbe.handlers(database, "unused"), MANUAL, new AtomicLong())) {
            get(clock.ready());
            get(clock.submit(context -> {
                context.register(schedule("legacy", 1, 25, null, 0, 2));
                context.recordIntent("legacy-effect", "previous data");
                return null;
            }));
        }
        List<String> original;
        try (var database = SqliteDatabase.open(path)) {
            database.submit(() -> database.inTransaction(() -> database.currentWrite().update("""
                    UPDATE ve_time_clock SET calendar_version = 1, committed_tick = 15,
                    target_tick = 30, boundary_tick = 25, remainder_ns = 42 WHERE singleton = 1
                    """))).get(5, TimeUnit.SECONDS);
            original = legacyCalendarRows(database);
        }
        try (var database = SqliteDatabase.open(path)) {
            var rejected = runtime(database, Map.of(), MANUAL, new AtomicLong());
            assertThatThrownBy(() -> get(rejected.ready())).hasRootCauseMessage("Unsupported persisted economic calendar version");
            assertThatThrownBy(() -> get(rejected.submit(context -> "must not run")))
                    .hasCauseInstanceOf(java.util.concurrent.RejectedExecutionException.class);
            assertThatThrownBy(rejected::close).hasMessageContaining("did not stop cleanly");
            assertThat(legacyCalendarRows(database)).isEqualTo(original);
        }
        assertThat(path).isRegularFile();
    }

    private static List<String> legacyCalendarRows(SqliteDatabase database) {
        return database.read(scope -> scope.query("""
                SELECT printf('%d/%d/%d/%d/%d/%d/%d/%s/%d/%d/%s', calendar_version, day_length,
                    committed_tick, target_tick, boundary_tick, remainder_ns, sequence, schedule_id,
                    due_tick, occurrence_index, intent_key)
                FROM ve_time_clock CROSS JOIN ve_time_schedule CROSS JOIN ve_time_intent
                """, row -> row.getString(1)));
    }

    @Test
    void ordersDueTasksAndQueuedCommandsAcrossAStrictBarrier() throws Exception {
        var firstBatch = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var time = new AtomicLong();
        var handler = new EconomicScheduler.Handler(1, (execution, task) -> {
            if (task.schedule().id().equals("z-first") && task.cursor() == 0) {
                firstBatch.countDown();
                await(release);
                execution.recordIntent("batch", "first");
                return EconomicScheduler.Outcome.CONTINUE;
            }
            execution.recordIntent(task.schedule().id(), "done");
            return EconomicScheduler.Outcome.SUCCEEDED;
        });
        try (var database = open("barrier");
                var clock = runtime(database, Map.of("fixture", handler), MANUAL, time)) {
            get(clock.ready());
            get(clock.submit(execution -> {
                execution.register(schedule("z-first", 1, 5, null, 0, 2));
                execution.register(schedule("a-second", 1, 5, null, 0, 1));
                return null;
            }));
            get(clock.advance(new EconomicDuration(12)));
            assertThat(firstBatch.await(5, TimeUnit.SECONDS)).isTrue();
            try {
                assertThat(clock.snapshot().clock().boundary()).isEqualTo(new EconomicTime(5));
                assertThat(clock.snapshot().clock().committed()).isEqualTo(new EconomicTime(0));
                var first = clock.submit(execution -> { execution.recordIntent("command1", "input"); return "first"; });
                var second = clock.submit(execution -> { execution.recordIntent("command2", "input"); return "second"; });
                assertThatThrownBy(() -> get(clock.submit(execution -> "unaccepted")))
                        .hasCauseInstanceOf(java.util.concurrent.RejectedExecutionException.class);
                assertThat(first).isNotDone();
                release.countDown();
                assertThat(get(first).executedAt()).isEqualTo(new EconomicTime(5));
                assertThat(get(first).executionSequence()).isLessThan(get(second).executionSequence());
                eventually(() -> clock.snapshot().clock().committed().tick() == 12);
                assertThat(intents(database)).containsExactly("batch", "z-first", "a-second", "command1", "command2");
            } finally {
                release.countDown();
            }
        }
    }

    @Test
    void anchorsCyclesAndReplacesOnlyExpectedFutureRevisions() throws Exception {
        var handler = new EconomicScheduler.Handler(1, (execution, task) -> {
            execution.recordIntent(task.schedule().id() + "/" + task.index(), "fixture");
            return EconomicScheduler.Outcome.SUCCEEDED;
        });
        try (var database = open("cycles");
                var clock = runtime(database, Map.of("fixture", handler), MANUAL, new AtomicLong())) {
            get(clock.ready());
            get(clock.submit(execution -> {
                execution.register(schedule("fixed", 1, 0, 3L, 1, 1));
                execution.register(schedule("rolling", 1, 2, 3L, 1, 1));
                execution.register(schedule("cancel", 1, 6, null, 0, 1));
                assertThat(execution.cancel("cancel", 2)).isFalse();
                assertThat(execution.cancel("cancel", 1)).isTrue();
                execution.register(schedule("replace", 1, 6, null, 0, 1));
                execution.replace(1, schedule("replace", 2, 4, null, 0, 1));
                return null;
            }));
            assertThatThrownBy(() -> get(clock.submit(execution -> {
                execution.register(schedule("same-tick", 1, 0, null, 0, 1));
                return null;
            }))).hasCauseInstanceOf(IllegalArgumentException.class);
            get(clock.advance(new EconomicDuration(10)));
            eventually(() -> clock.snapshot().clock().committed().tick() == 10);
            assertThat(intents(database)).containsExactly("fixed/1", "replace/0", "rolling/1", "fixed/2", "rolling/2", "fixed/3");
            List<Long> dueTimes = database.read(scope -> scope.query(
                    "SELECT scheduled_at FROM ve_time_completion ORDER BY execution_sequence", row -> row.getLong(1)));
            assertThat(dueTimes).containsExactly(3L, 4L, 5L, 6L, 8L, 9L);
        }
    }

    @Test
    void sampledDriversAndManualInputAgreeAndDiscardPauseAndProtectionIntervals() throws Exception {
        for (int multiplier : List.of(0, 1, 4)) {
            var time = new AtomicLong();
            try (var database = open("driver-" + multiplier);
                    var clock = runtime(database, Map.of(), new EconomicRuntime.Options(2, 2, multiplier, 60_000, 1000, 500), time)) {
                get(clock.ready());
                if (multiplier == 0) {
                    get(clock.advance(new EconomicDuration(8)));
                } else {
                    for (int samples = 0; samples < 16; samples++) {
                        time.addAndGet(500_000_000L / multiplier);
                        clock.sample();
                    }
                }
                eventually(() -> clock.snapshot().clock().committed().tick() == 8);
                assertThat(clock.snapshot().clock().remainderNanos()).isZero();
                get(clock.pause(true));
                assertThat(clock.snapshot().phase()).isEqualTo(EconomicRuntime.Phase.PAUSED);
                time.addAndGet(100_000_000_000L);
                clock.sample();
                get(clock.pause(false));
                clock.protect(true);
                assertThat(clock.snapshot().phase()).isEqualTo(EconomicRuntime.Phase.BACKPRESSURE);
                time.addAndGet(100_000_000_000L);
                clock.sample();
                clock.protect(false);
                assertThat(clock.snapshot().clock().target().tick()).isEqualTo(8);
                if (multiplier == 0) {
                    get(clock.advance(new EconomicDuration(1)));
                } else {
                    time.addAndGet(1_000_000_000L / multiplier);
                    clock.sample();
                }
                eventually(() -> clock.snapshot().clock().committed().tick() == 9);
                clock.close();
                clock.close();
            }
        }
    }

    @ParameterizedTest(name = "crash at {0}")
    @CsvSource({"target, false, 0", "boundary, true, 0", "rollback, true, 0", "partial, true, 1", "complete, true, 2"})
    void restoresDurablePositionsAndExactlyOnceEffects(String point, boolean openedBoundary, int committedEffects) throws Exception {
        Path databaseFile = directory.resolve("crash.sqlite");
        Path log = directory.resolve("child.log");
        var child = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp", System.getProperty("ve.sqlite.testClasspath"), EconomicCrashProbe.class.getName(), databaseFile.toString(), point)
                .redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try {
            assertThat(child.waitFor(20, TimeUnit.SECONDS)).isTrue();
            assertThat(child.exitValue()).withFailMessage(Files.readString(log)).isEqualTo(47);
        } finally {
            if (child.isAlive()) {
                child.destroyForcibly().waitFor(5, TimeUnit.SECONDS);
            }
        }
        try (var database = EconomicTestLedger.open(databaseFile)) {
            var store = new SqliteEconomicTimeStore(database);
            var previous = database.submit(() -> database.inTransaction(store::load)).get(5, TimeUnit.SECONDS);
            assertThat(previous.target().tick()).isEqualTo(9);
            assertThat(previous.committed().tick()).isZero();
            assertThat(previous.boundary()).isEqualTo(openedBoundary ? new EconomicTime(5) : null);
            assertThat(previous.remainderNanos()).isEqualTo(123);
            assertThat(intents(database)).hasSize(committedEffects);
            assertThat(EconomicTestLedger.balance(database)).isEqualTo(committedEffects);
            try (var clock = runtime(database, EconomicCrashProbe.handlers(database, "recovery"), MANUAL, new AtomicLong())) {
                get(clock.ready());
                assertThat(clock.snapshot().clock().committed().tick()).isEqualTo(9);
                assertThat(clock.snapshot().clock().boundary()).isNull();
                assertThat(clock.snapshot().clock().remainderNanos()).isEqualTo(123);
                assertThat(intents(database)).containsExactly("fixture/0", "fixture/1");
                List<Integer> completions = database.read(scope -> scope.query(
                        "SELECT count(*) FROM ve_time_completion", row -> row.getInt(1)));
                assertThat(completions).containsExactly(1);
                assertThat(EconomicTestLedger.balance(database)).isEqualTo(2);
            }
        }
    }

    @Test
    void incompatibleCalendarAndUnknownHandlerFailClosedWithoutClearingWork() throws Exception {
        try (var database = open("unknown")) {
            var store = new SqliteEconomicTimeStore(database);
            var handlers = Map.of("fixture", new EconomicScheduler.Handler(1, (context, task) -> EconomicScheduler.Outcome.SUCCEEDED));
            var clock = runtime(database, handlers, MANUAL, new AtomicLong());
            get(clock.ready());
            get(clock.submit(context -> {
                context.register(schedule("saved", 1, 5, null, 0, 1));
                return null;
            }));
            clock.close();

            var wrong = new EconomicRuntime(new EconomicScheduler(database, store, handlers), database::dispatchEconomicPump,
                    new EconomicCalendar(1_201), MANUAL, new AtomicLong()::get);
            assertThatThrownBy(() -> get(wrong.ready())).hasCauseInstanceOf(IllegalStateException.class);
            assertThatThrownBy(wrong::close).hasMessageContaining("did not stop cleanly");

            var unknown = runtime(database, Map.of(), MANUAL, new AtomicLong());
            get(unknown.ready());
            get(unknown.advance(new EconomicDuration(10)));
            assertThatThrownBy(() -> get(unknown.termination())).hasCauseInstanceOf(IllegalStateException.class);
            assertThat(unknown.snapshot().clock().boundary()).isEqualTo(new EconomicTime(5));
            assertThat(intents(database)).isEmpty();
            assertThatThrownBy(unknown::close).hasMessageContaining("did not stop cleanly");

            try (var repaired = runtime(database, handlers, MANUAL, new AtomicLong())) {
                get(repaired.ready());
                assertThat(repaired.snapshot().clock().committed().tick()).isEqualTo(10);
            }
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void ambiguousScheduledCommitQuarantinesWithoutRerunningHandler(boolean actuallyCommitted) throws Exception {
        Path file = directory.resolve("quarantine.sqlite");
        var armed = new AtomicBoolean();
        var calls = new AtomicInteger();
        try (var database = SqliteDatabase.open(file, SqliteSchema.current(), path -> SqliteDatabaseTest.faulting(
                SqliteConnections.open(path, false, false), armed, "COMMIT", actuallyCommitted, false))) {
            var handler = new EconomicScheduler.Handler(1, (execution, task) -> {
                calls.incrementAndGet();
                execution.recordIntent("ambiguous", "test");
                armed.set(true);
                return EconomicScheduler.Outcome.SUCCEEDED;
            });
            var clock = runtime(database, Map.of("fixture", handler), MANUAL, new AtomicLong());
            get(clock.ready());
            get(clock.submit(context -> {
                context.register(schedule("ambiguous", 1, 5, null, 0, 1));
                return null;
            }));
            get(clock.advance(new EconomicDuration(5)));
            assertThatThrownBy(() -> get(clock.termination())).hasCauseInstanceOf(SqliteFailure.class)
                    .satisfies(failure -> assertThat(((SqliteFailure) failure.getCause()).kind())
                            .isEqualTo(SqliteFailure.Kind.UNKNOWN_COMMIT));
            assertThat(calls).hasValue(1);
            assertThat(clock.snapshot().clock().committed().tick()).isZero();
            assertThat(clock.snapshot().clock().boundary().tick()).isEqualTo(5);
            assertThatThrownBy(clock::close).hasMessageContaining("did not stop cleanly");
        }
        assertThat(SqliteDatabase.quarantineMarker(file)).isRegularFile();
        assertThatThrownBy(() -> SqliteDatabase.open(file)).isInstanceOf(SqliteFailure.class);
        try (var reader = SqliteConnections.open(file, true, true)) {
            var scope = new SqliteUnitOfWork(reader, true);
            assertThat(scope.query("SELECT intent_key FROM ve_time_intent", row -> row.getString(1)))
                    .hasSize(actuallyCommitted ? 1 : 0);
        }
    }

    @Test
    void retryingAnUnenqueuedWakeupPreservesWorkAndClosePersistsFractionAndPause() throws Exception {
        var time = new AtomicLong();
        var reject = new AtomicBoolean();
        var rejections = new AtomicInteger();
        var options = new EconomicRuntime.Options(2, 1, 1, 60_000, 1000, 500);
        try (var database = open("cutoff")) {
            var store = new SqliteEconomicTimeStore(database);
            try (var clock = new EconomicRuntime(new EconomicScheduler(database, store, Map.of()), pump -> {
                if (reject.getAndSet(false)) {
                    rejections.incrementAndGet();
                    throw new java.util.concurrent.RejectedExecutionException("fixture saturation");
                }
                database.dispatchEconomicPump(pump);
            }, EconomicCalendar.DEFAULT, options, time::get)) {
                get(clock.ready());
                database.submit(() -> null).get(5, TimeUnit.SECONDS);
                reject.set(true);
                time.set(1_250_000_000L);
                clock.sample();
                eventually(() -> clock.snapshot().clock().committed().tick() == 1);
                assertThat(rejections).hasValue(1);
                assertThat(clock.snapshot().clock().remainderNanos()).isEqualTo(250_000_000);
                time.set(1_500_000_000L);
                get(clock.pause(true));
            }
        }
        time.set(1_000_000_000_000L);
        try (var database = open("cutoff");
                var clock = runtime(database, Map.of(), options, time)) {
            get(clock.ready());
            assertThat(clock.snapshot().phase()).isEqualTo(EconomicRuntime.Phase.PAUSED);
            assertThat(clock.snapshot().clock().target().tick()).isEqualTo(1);
            assertThat(clock.snapshot().clock().remainderNanos()).isEqualTo(500_000_000);
            get(clock.pause(false));
            time.addAndGet(750_000_000);
        }
        try (var database = open("cutoff");
                var clock = runtime(database, Map.of(), MANUAL, time)) {
            get(clock.ready());
            assertThat(clock.snapshot().clock().target().tick()).isEqualTo(2);
            assertThat(clock.snapshot().clock().committed().tick()).isEqualTo(2);
            assertThat(clock.snapshot().clock().remainderNanos()).isEqualTo(250_000_000);
        }
    }

    @Test
    void measuresIsolatedPeriodicWorkloadAndRejectsSameTickRecursiveScheduling() throws Exception {
        var handler = new EconomicScheduler.Handler(1, (execution, task) -> {
            assertThatThrownBy(() -> execution.register(schedule("same-tick", 1, execution.at().tick(), null, 0, 1)))
                    .isInstanceOf(IllegalArgumentException.class);
            execution.recordIntent("sample/" + task.index(), "fixture");
            return EconomicScheduler.Outcome.SUCCEEDED;
        });
        try (var database = open("sample");
                var clock = new EconomicRuntime(new EconomicScheduler(database, new SqliteEconomicTimeStore(database),
                        Map.of("fixture", handler)), database::dispatchEconomicPump, EconomicCalendar.DEFAULT,
                        MANUAL, System::nanoTime)) {
            get(clock.ready());
            get(clock.submit(context -> {
                context.register(schedule("sample", 1, 0, 1L, 1, 1));
                return null;
            }));
            long start = System.nanoTime();
            get(clock.advance(new EconomicDuration(100)));
            // Measure the 100 durable writes even on slow Windows CI disks. This sample is not a 5 s SLA.
            eventually(() -> clock.snapshot().clock().committed().tick() == 100, Duration.ofSeconds(30));
            assertThat(intents(database)).hasSize(100);
            System.out.printf("Economic SQLite sample: 100 boundaries in %.2f ms, latest queue wait %.3f ms%n",
                    (System.nanoTime() - start) / 1_000_000.0, clock.snapshot().lastQueueWaitNanos() / 1_000_000.0);
        }
    }

    @Test
    void rejectsAnEarlierDevelopmentSchemaWithoutRebuildingTheFile() throws Exception {
        Path file = directory.resolve("old.sqlite");
        try (var legacy = SqliteDatabase.open(file, SqliteSchema.load(), path -> SqliteConnections.open(path, false, false))) {
            assertThat(legacy.read(scope -> scope.query("SELECT singleton FROM ve_schema_identity", row -> row.getInt(1)))
                    .size()).isEqualTo(1);
        }
        byte[] previous = Files.readAllBytes(file);
        assertThatThrownBy(() -> SqliteDatabase.open(file)).isInstanceOfSatisfying(SqliteFailure.class, problem ->
                assertThat(problem.kind()).isEqualTo(SqliteFailure.Kind.SCHEMA_MISMATCH));
        assertThat(Files.readAllBytes(file)).isEqualTo(previous);
    }

    @Test
    void cannotSilentlyRecreateAMissingClockRow() throws Exception {
        var time = new AtomicLong();
        try (var database = open("missing-clock")) {
            try (var clock = runtime(database, Map.of(), MANUAL, time)) {
                get(clock.ready());
                get(clock.advance(new EconomicDuration(9)));
            }
            database.submit(() -> database.inTransaction(
                    () -> database.currentWrite().update("DELETE FROM ve_time_clock WHERE singleton = 1")))
                    .get(5, TimeUnit.SECONDS);
            var failed = runtime(database, Map.of(), MANUAL, time);
            assertThatThrownBy(() -> get(failed.ready())).hasRootCauseMessage("Missing authoritative economic clock row");
            assertThatThrownBy(failed::close).hasMessageContaining("did not stop cleanly");
        }
    }

    private SqliteDatabase open(String name) {
        return SqliteDatabase.open(directory.resolve(name + ".sqlite"));
    }

    private static EconomicRuntime runtime(SqliteDatabase db, Map<String, EconomicScheduler.Handler> handlers,
                                           EconomicRuntime.Options options, AtomicLong time) {
        return new EconomicRuntime(new EconomicScheduler(db, new SqliteEconomicTimeStore(db), handlers),
                db::dispatchEconomicPump, EconomicCalendar.DEFAULT, options, time::get);
    }

    private static EconomicSchedule schedule(String id, long revision, long anchor, Long interval, long index, long size) {
        return new EconomicSchedule(id, revision, "fixture", 1, "", new EconomicTime(anchor),
                interval == null ? null : new EconomicDuration(interval), index, size);
    }

    private static List<String> intents(SqliteDatabase db) {
        return db.read(scope -> scope.query("SELECT intent_key FROM ve_time_intent ORDER BY execution_sequence",
                row -> row.getString(1)));
    }

    private static <T> T get(CompletableFuture<T> future) throws Exception {
        return future.get(5, TimeUnit.SECONDS);
    }

    private static void await(CountDownLatch latch) {
        try {
            assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new AssertionError(error);
        }
    }

    private static void eventually(BooleanSupplier condition) throws InterruptedException {
        eventually(condition, Duration.ofSeconds(5));
    }

    private static void eventually(BooleanSupplier condition, Duration timeout) throws InterruptedException {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) {
            Thread.sleep(1);
        }
        assertThat(condition.getAsBoolean()).isTrue();
    }
}

package com.bbmurloc.victoriaeconomics.persistence.sqlite;

import com.bbmurloc.victoriaeconomics.actor.ActorService.SystemUse;
import com.bbmurloc.victoriaeconomics.item.ItemTransfers;
import com.bbmurloc.victoriaeconomics.item.ItemTransfers.*;
import com.bbmurloc.victoriaeconomics.item.PracticalItemConversion;
import com.bbmurloc.victoriaeconomics.item.PracticalItemConversion.IncompleteConversion;
import com.bbmurloc.victoriaeconomics.time.EconomicRuntime;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static com.bbmurloc.victoriaeconomics.persistence.sqlite.M1LedgerTest.*;
import static org.assertj.core.api.Assertions.*;

class PracticalItemConversionTest {
    private static final String IRON = "minecraft:iron_ingot";
    @TempDir Path dir;

    @Test
    void correctOrderingConservesItemsAndCompletedRequestsNeverReapply() throws Exception {
        try (var db = SqliteDatabase.open(dir.resolve("round-trip.sqlite")); var clock = runtime(db)) {
            var f = new Fixture(db, clock, null);
            var world = new World(8);
            var deposit = f.request(Direction.DEPOSIT, 4);
            var deposited = f.submit(deposit, world.snapshot(), world);
            var remove = world.queued();
            assertThat(f.stock()).isEqualTo(20);
            assertThat(f.records.pending()).singleElement().satisfies(row ->
                    assertThat(row.operation().state()).isEqualTo(State.WORLD_AUTHORIZED));
            remove.run();
            assertThat(get(deposited).outcome()).isEqualTo(State.FINALIZED);
            assertThat(world.count).isEqualTo(4);
            assertThat(f.stock()).isEqualTo(24);
            assertThat(get(f.submit(deposit, world.snapshot(), world)).id()).isEqualTo(get(deposited).id());
            assertThatThrownBy(() -> get(f.submit(new Request(deposit.player(), deposit.owner(),
                    deposit.id(), deposit.direction(), deposit.good(), 3, 1), world.snapshot(), world)))
                    .hasCauseInstanceOf(IllegalArgumentException.class);

            world.count = 0; // Player moved the remainder to a different slot.
            var withdrawal = f.request(Direction.WITHDRAW, 3);
            var withdrawn = f.submit(withdrawal, world.snapshot(), world);
            var give = world.queued();
            assertThat(f.stock()).isEqualTo(21);
            assertThat(world.count).isZero();
            give.run();
            assertThat(get(withdrawn).outcome()).isEqualTo(State.FINALIZED);
            assertThat(world.count).isEqualTo(3);
            assertThat(get(f.submit(withdrawal, world.snapshot(), world)).id()).isEqualTo(get(withdrawn).id());
            assertThat(world.invocations.get()).isEqualTo(2);
            assertThat(f.stock()).isEqualTo(21);
            assertThat(f.records.pending()).isEmpty();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"unknown", "insufficient-items", "nonstandard", "wrong-item", "stock", "full", "stack-limit", "wrong-owner", "restricted"})
    void rejectsInvalidOperationsBeforeDispatch(String problem) throws Exception {
        try (var db = SqliteDatabase.open(dir.resolve("preflight.sqlite")); var clock = runtime(db)) {
            var f = new Fixture(db, clock, null);
            var world = new World(8);
            Request d = f.request(Direction.DEPOSIT, 4);
            Request w = f.request(Direction.WITHDRAW, 4);
            if (problem.equals("restricted")) {
                get(clock.submit(tx -> {
                    f.services.actors.restrict(tx, SystemUse.RESTRICTION, d.owner(), true, "fixture", id());
                    return null;
                }));
            }
            var result = switch (problem) {
                case "unknown" -> f.submit(new Request(d.player(), d.owner(), d.id(), d.direction(), "ve:unknown", 0, 4),
                        world.snapshot(), world);
                case "insufficient-items" -> f.submit(d, new Slot(IRON, 2, true, 64), world);
                case "nonstandard" -> f.submit(d, new Slot(IRON, 8, false, 64), world);
                case "wrong-item" -> f.submit(d, new Slot("minecraft:gold_ingot", 8, true, 64), world);
                case "stock" -> f.submit(f.request(Direction.WITHDRAW, 11), new Slot("minecraft:air", 0, true, 64), world);
                case "full" -> f.submit(w, world.snapshot(), world);
                case "stack-limit" -> f.submit(w, new Slot("minecraft:air", 0, true, 1), world);
                case "wrong-owner" -> f.submit(new Request(id(), d.owner(), d.id(), d.direction(), d.good(), 0, 4),
                        world.snapshot(), world);
                case "restricted" -> f.submit(d, world.snapshot(), world);
                default -> throw new AssertionError(problem);
            };
            assertThatThrownBy(() -> get(result)).hasCauseInstanceOf(IllegalArgumentException.class);
            assertThat(world.tasks).isEmpty();
            assertThat(world.count).isEqualTo(8);
            assertThat(f.stock()).isEqualTo(20);
            assertThat(f.records.pending()).isEmpty();
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void unknownCommitAfterRemovalNeverReportsSuccess(boolean commitReachedStorage) throws Exception {
        Path path = dir.resolve("unknown-credit.sqlite");
        var armed = new AtomicBoolean();
        UUID operation;
        try (var db = SqliteDatabase.open(path, SqliteSchema.current(), file -> SqliteDatabaseTest.faulting(
                SqliteConnections.open(file, false, false), armed, "COMMIT", commitReachedStorage, false))) {
            var clock = runtime(db);
            var f = new Fixture(db, clock, null);
            var world = new World(8);
            Request request = f.request(Direction.DEPOSIT, 2);
            var result = f.submit(request, world.snapshot(), world);
            var remove = world.queued();
            operation = f.records.pending().getFirst().operation().id();
            armed.set(true);
            remove.run();
            assertThatThrownBy(() -> get(result)).hasCauseInstanceOf(IncompleteConversion.class);
            assertThat(world.count).isEqualTo(6);
            assertThatThrownBy(() -> get(f.submit(request, world.snapshot(), world)))
                    .isInstanceOf(java.util.concurrent.ExecutionException.class);
            assertThat(world.tasks).isEmpty();
            assertThatThrownBy(clock::close).hasMessageContaining("did not stop cleanly");
        }
        assertThat(SqliteDatabase.quarantineMarker(path)).isRegularFile();
        assertThatThrownBy(() -> SqliteDatabase.open(path)).isInstanceOf(SqliteFailure.class);
        try (var read = SqliteConnections.open(path, true, false)) {
            var snapshot = new SqliteUnitOfWork(read, true);
            assertThat(snapshot.query("SELECT state FROM m1_item_operation WHERE id=?", row -> row.getString(1),
                    operation.toString())).containsExactly(commitReachedStorage ? "CLOSED" : "WORLD_AUTHORIZED");
            assertThat(snapshot.query("SELECT count(*) FROM m1_stock_movement WHERE kind='ITEM_DEPOSIT' AND operation=?",
                    row -> row.getInt(1), operation.toString())).containsExactly(commitReachedStorage ? 1 : 0);
        }
    }

    @Test
    void onlyOneConversionPerPlayerCanDispatchAndKnownNoChangeRestoresDebit() throws Exception {
        try (var db = SqliteDatabase.open(dir.resolve("concurrent.sqlite")); var clock = runtime(db)) {
            var f = new Fixture(db, clock, null);
            var world = new World(0);
            world.delivery = Delivery.NO_CHANGE;
            var request = f.request(Direction.WITHDRAW, 2);
            var first = f.submit(request, world.snapshot(), world);
            var give = world.queued();
            assertThat(f.stock()).isEqualTo(18);
            var same = get(f.submit(request, world.snapshot(), world));
            assertThat(same.state()).isEqualTo(State.WORLD_AUTHORIZED);
            assertThatThrownBy(() -> get(f.submit(f.request(Direction.WITHDRAW, 2), world.snapshot(), world)))
                    .hasCauseInstanceOf(IllegalArgumentException.class);
            assertThat(world.tasks).isEmpty();
            give.run();
            assertThat(get(first).outcome()).isEqualTo(State.ABORTED);
            assertThat(f.stock()).isEqualTo(20);
            assertThat(world.count).isZero();
            assertThat(f.records.pending()).isEmpty();
        }
    }

    @Test
    void realDatabaseWriteFailureAfterRemovalSurvivesReopenWithoutReplay() throws Exception {
        Path path = dir.resolve("failed-credit.sqlite");
        var failWrite = new AtomicInteger();
        M1SettlementTest.Fixture data;
        Request request;
        UUID operation;
        var world = new World(8);
        try (var db = SqliteDatabase.open(path, SqliteSchema.current(), file -> M1SettlementTest.faulting(
                SqliteConnections.open(file, false, false), "INSERT INTO m1_stock_movement", failWrite));
                var clock = runtime(db)) {
            var f = new Fixture(db, clock, null);
            data = f.data;
            request = f.request(Direction.DEPOSIT, 2);
            var result = f.submit(request, world.snapshot(), world);
            var remove = world.queued();
            operation = f.records.pending().getFirst().operation().id();
            failWrite.set(1);
            remove.run();
            assertThatThrownBy(() -> get(result)).hasCauseInstanceOf(IncompleteConversion.class);
            assertThat(world.count).isEqualTo(6);
            assertThat(f.stock()).isEqualTo(20);
            assertThat(f.records.inspect(operation).orElseThrow().operation().state()).isEqualTo(State.WORLD_AUTHORIZED);
        }
        try (var db = SqliteDatabase.open(path); var clock = runtime(db)) {
            var f = new Fixture(db, clock, data);
            assertThat(get(f.submit(request, world.snapshot(), world)).id()).isEqualTo(operation);
            assertThat(world.tasks).isEmpty();
            assertThat(world.invocations.get()).isOne();
            assertThat(f.stock()).isEqualTo(20);
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void ambiguousDeliveryAfterDebitIsQueryableAndCannotReplayOnRestart(boolean itemChanged) throws Exception {
        Path path = dir.resolve("failed-delivery.sqlite");
        M1SettlementTest.Fixture data;
        Request request;
        var world = new World(0);
        world.delivery = itemChanged ? Delivery.SAVE_UNCONFIRMED : Delivery.WORLD_ERROR;
        try (var db = SqliteDatabase.open(path); var clock = runtime(db)) {
            var f = new Fixture(db, clock, null);
            data = f.data;
            request = f.request(Direction.WITHDRAW, 2);
            var result = f.submit(request, world.snapshot(), world);
            var give = world.queued();
            assertThat(f.stock()).isEqualTo(18);
            give.run();
            assertThat(get(result).state()).isEqualTo(State.QUARANTINED);
            assertThat(world.count).isEqualTo(itemChanged ? 2 : 0);
        }
        try (var db = SqliteDatabase.open(path); var clock = runtime(db)) {
            var f = new Fixture(db, clock, data);
            assertThat(f.records.pending()).singleElement().satisfies(row -> {
                assertThat(row.operation().version()).endsWith(world.delivery.name());
                assertThat(row.sequence()).isPositive();
            });
            assertThat(get(f.submit(request, world.snapshot(), world)).state()).isEqualTo(State.QUARANTINED);
            assertThatThrownBy(() -> get(f.submit(f.request(Direction.WITHDRAW, 2), world.snapshot(), world)))
                    .hasCauseInstanceOf(IllegalArgumentException.class);
            assertThat(world.tasks).isEmpty();
            assertThat(f.stock()).isEqualTo(18);
        }
    }

    private static final class Fixture {
        final EconomicRuntime clock;
        final M1SettlementTest.Services services;
        final M1SettlementTest.Fixture data;
        final SqliteItemTransfers records;
        final PracticalItemConversion conversion;

        Fixture(SqliteDatabase db, EconomicRuntime clock, M1SettlementTest.Fixture data) throws Exception {
            this.clock = clock;
            services = new M1SettlementTest.Services(db);
            this.data = data == null ? get(clock.submit(services::prepare)).result() : data;
            records = new SqliteItemTransfers(db);
            var transfers = new ItemTransfers(this.data.stock().location(), services.actors, services.inventory,
                    services.goods, records);
            conversion = new PracticalItemConversion(clock, transfers);
        }

        Request request(Direction direction, int amount) {
            return new Request(data.sellerPlayer(), data.stock().owner(), id(), direction, data.stock().good(), 0, amount);
        }

        long stock() throws Exception {
            return get(clock.submit(tx -> services.inventory.position(data.stock()).total())).result();
        }

        CompletableFuture<Operation> submit(Request request, Slot slot, World world) {
            return conversion.convert(request, slot, world.tasks::add, world);
        }
    }

    private static final class World implements Function<Operation, Delivery> {
        final LinkedBlockingQueue<Runnable> tasks = new LinkedBlockingQueue<>();
        final AtomicInteger invocations = new AtomicInteger();
        int count;
        Delivery delivery = Delivery.SAVED;

        World(int count) { this.count = count; }

        Slot snapshot() { return new Slot(count == 0 ? "minecraft:air" : IRON, count, true, 64); }

        Runnable queued() throws InterruptedException {
            Runnable task = tasks.poll(10, TimeUnit.SECONDS);
            assertThat(task).isNotNull();
            return task;
        }

        @Override public Delivery apply(Operation op) {
            invocations.incrementAndGet();
            if (delivery == Delivery.WORLD_ERROR) throw new IllegalStateException("Injected world handling failure");
            if (delivery != Delivery.NO_CHANGE) {
                count += op.plan().direction() == Direction.DEPOSIT ? -op.plan().quantity() : op.plan().quantity();
            }
            return delivery;
        }
    }
}

package com.bbmurloc.victoriaeconomics.persistence.sqlite;

import com.bbmurloc.victoriaeconomics.actor.ActorService;
import com.bbmurloc.victoriaeconomics.actor.ActorService.*;
import com.bbmurloc.victoriaeconomics.accounting.Accounting;
import com.bbmurloc.victoriaeconomics.accounting.Money;
import com.bbmurloc.victoriaeconomics.goods.GoodsCatalog;
import com.bbmurloc.victoriaeconomics.inventory.Inventory;
import com.bbmurloc.victoriaeconomics.time.*;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.assertj.core.api.Assertions.*;

class M1LedgerTest {
    @TempDir Path dir;

    @Test
    void inventoryTransferKeepsDepotAndPreservesQuantityAndHolds() throws Exception {
        try (var db = SqliteDatabase.open(dir.resolve("inventory.sqlite")); var runtime = runtime(db)) {
            var actors = new ActorService(new SqliteActors(db));
            var goods = GoodsCatalog.load(key -> true);
            var store = new SqliteInventory(db);
            var inventory = new Inventory(actors, goods, store);
            get(runtime.submit(tx -> {
                new SqliteGoods(db).initialize(goods);
                var custodian = actors.register(tx, SystemUse.REGISTRATION, Kind.PUBLIC_INSTITUTION, "depot", "fixture", id());
                var depot = inventory.initialize(custodian.id());
                UUID playerA = id(), playerB = id();
                var a = actors.personal(tx, playerA, id());
                var b = actors.personal(tx, playerB, id());
                var key = new Inventory.Key(a.id(), depot.id(), "ve:iron_ingot");
                var stock = inventory.position(key);
                store.change(tx, stock, new Inventory.Position(key, 20, 0), "TEST_FIXTURE", id());
                UUID hold = id();
                inventory.reserve(tx, key, Inventory.Purpose.TRADE, hold, 10);
                assertThatThrownBy(() -> inventory.release(tx, key, Inventory.Purpose.WITHDRAWAL, hold, 1))
                        .isInstanceOf(IllegalArgumentException.class);
                inventory.transferTrade(tx, key, b.id(), hold, 8);
                inventory.release(tx, key, Inventory.Purpose.TRADE, hold, 2);
                assertThat(inventory.query(playerA, key).total()).isEqualTo(12);
                var otherKey = new Inventory.Key(b.id(), depot.id(), key.good());
                assertThat(inventory.query(playerB, otherKey).available()).isEqualTo(8);
                assertThatThrownBy(() -> inventory.query(playerB, key)).isInstanceOf(IllegalArgumentException.class);
                assertThat(inventory.reconciled()).isTrue();
                return null;
            }));
        }
    }

    @Test
    void frozenGoodsCatalogRejectsIncompatibleRestartAndNonStandardItems() throws Exception {
        var goods = GoodsCatalog.load(key -> true);
        assertThat(goods.definitions()).hasSize(4);
        assertThat(goods.standardItem("minecraft:iron_ingot", false)).isEmpty();
        assertThat(goods.standardItem("minecraft:diamond", true)).isEmpty();
        assertThat(goods.standardItem("minecraft:iron_ingot", true)).contains(goods.require("ve:iron_ingot"));
        assertThatThrownBy(() -> GoodsCatalog.load(key -> !key.equals("minecraft:coal")))
                .isInstanceOf(IllegalArgumentException.class);
        var reversed = new GoodsCatalog(goods.definitions().reversed(), key -> true);
        assertThat(reversed.fingerprint()).isEqualTo(goods.fingerprint());
        var changed = new GoodsCatalog(goods.definitions().subList(1, 4), key -> true);
        Path path = dir.resolve("catalog.sqlite");
        try (var db = SqliteDatabase.open(path); var runtime = runtime(db)) {
            get(runtime.submit(tx -> { new SqliteGoods(db).initialize(goods); return null; }));
        }
        try (var db = SqliteDatabase.open(path); var runtime = runtime(db)) {
            assertThatThrownBy(() -> get(runtime.submit(tx -> { new SqliteGoods(db).initialize(changed); return null; })))
                    .hasCauseInstanceOf(IllegalStateException.class);
            get(runtime.submit(tx -> { new SqliteGoods(db).initialize(reversed); return null; }));
        }
    }

    @Test
    void moneyIsExactAndPublicSupplyAndTradeHoldsAreAuditable() throws Exception {
        assertThat(Money.parse("200.01").minor()).isEqualTo(20001);
        assertThatThrownBy(() -> Money.parse("0.001")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Money.parse("9999999999999999999")).isInstanceOf(ArithmeticException.class);
        try (var db = SqliteDatabase.open(dir.resolve("accounts.sqlite")); var runtime = runtime(db)) {
            var actors = new ActorService(new SqliteActors(db));
            var accounting = new Accounting(actors, new SqliteAccounting(db));
            var player = id();
            var trade = id();
            get(runtime.submit(tx -> {
                var person = actors.personal(tx, player, id());
                accounting.open(tx, player, person.id(), id());
                var config = new Accounting.Bootstrap("world-key", "treasury", 50_000);
                accounting.bootstrap(tx, config);
                accounting.bootstrap(tx, new Accounting.Bootstrap("world-key", "treasury", 60_000));
                var treasury = actors.register(tx, SystemUse.REGISTRATION, Kind.PUBLIC_INSTITUTION, "treasury", "fixture", id());
                accounting.reserveTrade(tx, treasury.id(), trade, 25_000);
                accounting.consumeTrade(tx, treasury.id(), person.id(), trade, 20_000);
                accounting.releaseTrade(tx, treasury.id(), trade, 5_000);
                assertThat(accounting.account(treasury.id()).available()).isEqualTo(30_000);
                var transfer = id();
                accounting.transfer(tx, player, person.id(), treasury.id(), 500, transfer);
                accounting.transfer(tx, player, person.id(), treasury.id(), 500, transfer);
                assertThatThrownBy(() -> accounting.transfer(tx, player, person.id(), treasury.id(), 100, transfer))
                        .isInstanceOf(IllegalArgumentException.class);
                assertThat(accounting.query(player, person.id()).total()).isEqualTo(19_500);
                assertThat(accounting.reconciled()).isTrue();
                return null;
            }));
        }
    }

    @Test
    void actorIdentityAuthorityRevocationAndRestartUseAuthoritativeTransactions() throws Exception {
        Path file = dir.resolve("actors.sqlite");
        UUID player = id(), delegate = id(), request = id();
        UUID person;
        try (var db = SqliteDatabase.open(file); var runtime = runtime(db)) {
            var actors = new ActorService(new SqliteActors(db));
            var a = runtime.submit(tx -> actors.personal(tx, player, request));
            var b = runtime.submit(tx -> actors.personal(tx, player, id()));
            person = get(a).result().id();
            assertThat(person).isNotEqualTo(player).isEqualTo(get(b).result().id());
            var enterprise = get(runtime.submit(tx -> actors.register(tx, SystemUse.REGISTRATION,
                    Kind.ENTERPRISE, "test-enterprise", "test", id()))).result();
            for (var kind : new Kind[]{Kind.POPULATION, Kind.PUBLIC_INSTITUTION}) {
                assertThat(get(runtime.submit(tx -> actors.register(tx, SystemUse.REGISTRATION,
                        kind, "fixture", "test", id()))).result().kind()).isEqualTo(kind);
            }
            assertThatThrownBy(() -> get(runtime.submit(tx -> actors.register(tx, SystemUse.RESTRICTION,
                    Kind.ENTERPRISE, "invalid", "test", id())))).hasCauseInstanceOf(IllegalArgumentException.class);
            UUID grant = get(runtime.submit(tx -> actors.grant(tx, SystemUse.AUTHORITY_ADMINISTRATION,
                    enterprise.id(), delegate, Permission.TRADE_OFFER, "fixture", id()))).result();
            get(runtime.submit(tx -> actors.authorize(delegate, enterprise.id(), Permission.TRADE_OFFER)));
            assertThatThrownBy(() -> get(runtime.submit(tx -> actors.authorize(delegate, enterprise.id(), Permission.ACCOUNT_OPEN))))
                    .hasCauseInstanceOf(IllegalArgumentException.class);
            var revoke = runtime.submit(tx -> { actors.revoke(tx, SystemUse.AUTHORITY_ADMINISTRATION, grant, "fixture", id()); return null; });
            var stale = runtime.submit(tx -> actors.authorize(delegate, enterprise.id(), Permission.TRADE_OFFER));
            get(revoke);
            assertThatThrownBy(() -> get(stale)).hasCauseInstanceOf(IllegalArgumentException.class);
            get(runtime.submit(tx -> { actors.restrict(tx, SystemUse.RESTRICTION, person, true, "fixture", id()); return null; }));
            assertThatThrownBy(() -> get(runtime.submit(tx -> actors.authorize(player, person, Permission.TRADE_OFFER))))
                    .hasCauseInstanceOf(IllegalArgumentException.class);
            get(runtime.submit(tx -> actors.authorize(player, person, Permission.TRADE_CANCEL)));
        }
        try (var db = SqliteDatabase.open(file); var runtime = runtime(db)) {
            var actors = new ActorService(new SqliteActors(db));
            assertThat(get(runtime.submit(tx -> actors.personal(tx, player, request))).result().id()).isEqualTo(person);
            assertThat(get(runtime.submit(tx -> actors.byId(person))).result().status()).isEqualTo(Status.RESTRICTED);
        }
    }

    static UUID id() { return UUID.randomUUID(); }

    static <T> T get(CompletableFuture<T> future) throws Exception {
        return future.get(10, TimeUnit.SECONDS);
    }

    static EconomicRuntime runtime(SqliteDatabase db) throws Exception {
        var runtime = new EconomicRuntime(new EconomicScheduler(db, new SqliteEconomicTimeStore(db), Map.of()),
                db::dispatchEconomicPump, EconomicCalendar.DEFAULT,
                new EconomicRuntime.Options(64, 8, 0, 1000, 10000, 5000), System::nanoTime);
        get(runtime.ready());
        return runtime;
    }
}

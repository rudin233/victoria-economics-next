package com.bbmurloc.victoriaeconomics.persistence.sqlite;

import com.bbmurloc.victoriaeconomics.accounting.Accounting;
import com.bbmurloc.victoriaeconomics.actor.ActorService;
import com.bbmurloc.victoriaeconomics.actor.ActorService.*;
import com.bbmurloc.victoriaeconomics.goods.GoodsCatalog;
import com.bbmurloc.victoriaeconomics.inventory.Inventory;
import com.bbmurloc.victoriaeconomics.settlement.Settlement;
import com.bbmurloc.victoriaeconomics.inventory.Inventory.Key;
import com.bbmurloc.victoriaeconomics.prototype.Prototype;
import com.bbmurloc.victoriaeconomics.prototype.City;
import com.bbmurloc.victoriaeconomics.prototype.Prototype.Action;
import com.bbmurloc.victoriaeconomics.prototype.PrototypeRepository.Share;
import com.bbmurloc.victoriaeconomics.prototype.Scenario.Sector;
import com.bbmurloc.victoriaeconomics.time.*;
import com.bbmurloc.victoriaeconomics.time.EconomicScheduler.Execution;
import com.bbmurloc.victoriaeconomics.prototype.PrototypeRepository.Site;
import static com.bbmurloc.victoriaeconomics.prototype.Prototype.Plant.*;
import com.bbmurloc.victoriaeconomics.prototype.Exchange.Command;
import static com.bbmurloc.victoriaeconomics.prototype.Exchange.Command.*;
import com.bbmurloc.victoriaeconomics.prototype.ProductionPolicy.Setting;
import com.bbmurloc.victoriaeconomics.prototype.Governance.Motion;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static com.bbmurloc.victoriaeconomics.prototype.Prototype.Action.*;
import static com.bbmurloc.victoriaeconomics.prototype.Scenario.*;
import static com.bbmurloc.victoriaeconomics.prototype.Scenario.Sector.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.fail;

class PrototypeTest {
    @TempDir Path dir;
    final UUID alice = UUID.randomUUID(), bob = UUID.randomUUID();

    boolean integrated, commercial;
    final class World implements AutoCloseable {
        final SqliteDatabase db = SqliteDatabase.openPrototype(dir.resolve("world.sqlite"));
        final ActorService actors = new ActorService(new SqliteActors(db));
        final Accounting funds = new Accounting(actors, new SqliteAccounting(db), true);
        final GoodsCatalog goods = integrated ? GoodsCatalog.prototype(key -> true) : GoodsCatalog.load(key -> true);
        final Inventory inventory = new Inventory(actors, goods, new SqliteInventory(db));
        final Settlement settlement = new Settlement(actors, funds, inventory, goods, new SqliteSettlement(db));
        final java.util.Set<Site> sites = new java.util.HashSet<>();
        City.Survey survey=City.Survey.CLOSED;
        final Prototype game = new Prototype(new SqlitePrototype(db,commercial), actors, funds, inventory, settlement,
                integrated ? sites::contains : null,()->survey);
        long interruptAfter = -1;
        final EconomicScheduler scheduler = new EconomicScheduler(db, new SqliteEconomicTimeStore(db),
                Map.of(Prototype.CYCLE, new EconomicScheduler.Handler(1,(tx, occurrence) -> {
                    var result = game.handler().work().apply(tx,occurrence);
                    if (interruptAfter == tx.at().tick()) throw new IllegalStateException("Injected before commit");
                    return result;
                })));
        final EconomicRuntime clock = new EconomicRuntime(scheduler, db::dispatchEconomicPump,
                EconomicCalendar.DEFAULT, new EconomicRuntime.Options(16, 8, 0, 60_000, 10000, 5000), () -> 0);

        World() throws Exception {
            clock.ready().get(10, TimeUnit.SECONDS);
            call(tx -> {
                new SqliteGoods(db).initialize(goods);
                var depot = actors.register(tx, SystemUse.REGISTRATION, Kind.PUBLIC_INSTITUTION,
                        "m1/public-depot", "Approved M1 public depot", UUID.randomUUID());
                return inventory.initialize(depot.id());
            });
        }

        <T> T call(Function<Execution,T> op) throws Exception {
            return clock.submit(op).get(60, TimeUnit.SECONDS).result();
        }

        UUID investor() { return bob; }
        void live() throws Exception { call(tx -> game.initialize(tx, alice, true)); }

        // Isolate the previous commercial regression fixtures from additional suppliers.
        void init() throws Exception {
            live();
            if (integrated) call(tx -> db.currentWrite().update("UPDATE p01_company SET running=0 WHERE number>=91"));
        }

        void partner() throws Exception {
            call(tx -> game.invite(tx, alice, bob));
            call(tx -> game.join(tx, bob));
        }

        void act(Sector firm, Action action, long amount) throws Exception {
            call(tx -> game.act(tx, alice, firm, action, amount, UUID.randomUUID()));
        }

        void trade(UUID player, Command command, long units, long price) throws Exception {
            call(tx -> game.exchange(tx, player, 2, command, units, price, null, UUID.randomUUID()));
        }

        void tick(long amount) throws Exception {
            long target = clock.advance(new EconomicDuration(amount)).get(10, TimeUnit.SECONDS).target().tick();
            long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
            while (clock.snapshot().clock().committed().tick() < target) {
                if (clock.termination().isDone()) clock.termination().join();
                if (System.nanoTime() > end) fail("Clock did not advance: " + clock.snapshot());
                Thread.sleep(2);
            }
            reconcile();
        }

        void reconcile() throws Exception {
            call(tx -> {
                assertThat(funds.reconciled()).isTrue();
                assertThat(inventory.reconciled()).isTrue();
                assertThat(new SqliteAccounting(db).supply().total()).isEqualTo(integrated ? supply() : SUPPLY);
                if (integrated) for (var stats : game.indicators()) {
                    var area = stats.local();
                    assertThat(stats.employed()).isBetween(0,REGIONS.get(area.district()).workers());
                    var history = game.demand().stream().filter(x -> x.district() == area.district()).toList();
                    if (history.isEmpty()) continue;
                    long left = budget(area.income(),stats.savings()+area.spending()-area.income());
                    for (var demand : history) {
                        assertThat(demand.need()).isEqualTo(demand.tier().need(REGIONS.get(area.district())));
                        assertThat(demand.budget()).isEqualTo(left);
                        left -= demand.spent();
                    }
                    assertThat(left).isGreaterThanOrEqualTo(0);
                }
                for (var company : game.companies()) {
                    var r = game.report(tx, alice, company.number);
                    var operations = game.operations(company.number,-1);
                    assertThat(operations.profit()).isEqualTo(company.costs().profit());
                    assertThat(operations.cashFlow()).isEqualTo(company.costs().operatingCash());
                    assertThat(operations.change()).isEqualTo(game.available(company,company.sector.good));
                    long fixed = game.machines().stream().filter(m -> m.company() == company.number)
                            .mapToLong(m -> m.cost()).sum();
                    long pendingFixed = game.cargo().stream().filter(m -> m.buyer() == company.number && m.good().equals(TOOL))
                            .mapToLong(m -> m.landed()).sum();
                    long inbound = game.cargo().stream().filter(m -> m.buyer() == company.number)
                            .mapToLong(m -> m.landed()).sum();
                    var c = r.firm().costs();
                    if (company.local()) {
                        var holder = r.shares().getFirst();
                        assertThat(r.shares()).hasSize(1);
                        assertThat(holder.units()).isEqualTo(100);
                        assertThat(holder.owner()).isEqualTo(game.indicators().get(company.district).local().residents());
                    }
                    long capital = r.shares().stream().mapToLong(Share::capital).sum();
                    long dividends = r.shares().stream().mapToLong(Share::dividends).sum();
                    long wip = r.batch() == null ? 0 : r.batch().inputCost();
                    assertThat(r.cash().total()).isEqualTo(capital + c.operatingCash() - dividends - fixed - pendingFixed - c.retired());
                    long pendingOre = commercial ? db.currentWrite().query("""
                            SELECT coalesce(sum(units*price),0) FROM p18_ore
                            WHERE firm=? AND state IN ('PREPARED','REVIEW')
                            """, row -> row.getLong(1), company.number).getFirst() : 0;
                    assertThat(r.cash().reserved()).isEqualTo(pendingOre + (r.batch() == null ? 0 : r.batch().payroll()));
                    assertThat(r.cash().total() + c.materials() + c.finished() + wip + fixed + inbound)
                            .isEqualTo(capital + c.profit() - dividends);
                }
                return true;
            });
        }

        Prototype.Report firm(Sector s) throws Exception { return call(tx -> game.report(tx, alice, s)); }
        Prototype.Market status() throws Exception { return call(tx -> game.market(tx, alice)); }
        @Override public void close() { try (db; clock) { /* clock before database */ } }
    }

    @Test void twoInvestorsFromRealCapitalThroughSalesAndProRataDividend() throws Exception {
        try (var w = new World()) {
            w.init();
            w.partner();
            w.act(BAKERY, RAISE, 0);
            UUID order = UUID.randomUUID();
            for (int i = 0; i < 2; i++) w.call(tx -> w.game.act(tx, bob, BAKERY, INVEST, 0, order));
            assertThat(w.call(tx -> w.game.market(tx, bob)).wallet()).isEqualTo(90_000);
            assertThat(w.firm(BAKERY).cash().total()).isEqualTo(30_000);
            assertThat(w.firm(BAKERY).distributable()).isZero();
            assertThatThrownBy(() -> w.act(BAKERY, DIVIDEND, 1)).hasCauseInstanceOf(IllegalArgumentException.class);
            w.act(FARM, START, 0);
            w.act(BAKERY, START, 0);
            w.tick(20);
            assertThat(w.status().employed()).isEqualTo(60);
            assertThat(w.status().residents()).isEqualTo(WEALTH);
            var farm = w.firm(FARM);
            assertThat(farm.cash().reserved()).isEqualTo(900);
            assertThatThrownBy(() -> w.call(tx -> {
                w.funds.releaseTrade(tx, farm.firm().actor, farm.batch().id(), 900);
                return true;
            })).hasCauseInstanceOf(IllegalArgumentException.class);
            w.tick(20);
            assertThat(w.status().employed()).isEqualTo(100);
            assertThat(w.firm(BAKERY).batch().inputCost()).isEqualTo(1200);
            assertThat(w.firm(BAKERY).wheat()).isZero();
            w.act(FARM, STOP, 0);
            w.act(BAKERY, STOP, 0);
            w.tick(20);
            var r = w.firm(BAKERY);
            assertThat(r.firm().costs().revenue()).isEqualTo(2600);
            assertThat(r.firm().costs().cogs()).isEqualTo(2000);
            assertThat(r.distributable()).isEqualTo(600);
            assertThat(w.status().employed()).isZero();
            assertThat(w.status().region().purchased()).isEqualTo(10);
            assertThat(w.status().residents()).isEqualTo(WEALTH + 900 + 1700 - 2600);
            assertThat(r.bread()).isZero();
            assertThat(w.firm(FARM).wheat()).isEqualTo(30);
            long leftover = w.call(tx -> w.inventory.position(new Key(w.game.market(tx, alice).region().residents(),
                    w.inventory.depot().id(), BREAD)).total());
            assertThat(leftover).isZero();
            assertThatThrownBy(() -> w.act(BAKERY, DIVIDEND, 21)).hasCauseInstanceOf(IllegalArgumentException.class);
            UUID dividend = UUID.randomUUID();
            for (int i = 0; i < 2; i++) w.call(tx -> w.game.act(tx, alice, BAKERY, DIVIDEND, 10, dividend));
            assertThat(w.firm(BAKERY).mine()).extracting(Share::units, Share::dividends).containsExactly(20L, 200L);
            assertThat(w.call(tx -> w.game.report(tx, bob, BAKERY)).mine().dividends()).isEqualTo(100);
            assertThat(w.status().wallet()).isEqualTo(60_200);
            assertThat(w.call(tx -> w.game.market(tx, bob)).wallet()).isEqualTo(90_100);
            assertThat(w.firm(BAKERY).distributable()).isEqualTo(300);
            w.reconcile();
        }
    }

    @Test void authorityIsolationAndNoLoginMinting() throws Exception {
        try (var w = new World()) {
            assertThatThrownBy(() -> w.call(tx -> w.game.initialize(tx, alice, false))).hasCauseInstanceOf(IllegalArgumentException.class);
            w.init();
            assertThatThrownBy(w::init).hasCauseInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> w.call(tx -> w.game.join(tx, bob))).hasCauseInstanceOf(IllegalArgumentException.class);
            w.partner();
            w.call(tx -> w.game.join(tx, bob));
            assertThat(w.call(tx -> w.game.market(tx, bob)).wallet()).isEqualTo(PLAYER);
            var r = w.firm(FARM);
            for (var a : new Action[]{START, RAISE, PRICE, DIVIDEND, INVEST}) {
                assertThatThrownBy(() -> w.call(tx -> w.game.act(tx, bob, FARM, a, 1, UUID.randomUUID())))
                        .hasCauseInstanceOf(IllegalArgumentException.class);
            }
            for (boolean inbound : new boolean[]{true, false}) {
                assertThatThrownBy(() -> w.call(tx -> {
                    UUID owner = r.mine().owner(), firm = r.firm().actor;
                    w.funds.transfer(tx, alice, inbound ? owner : firm, inbound ? firm : owner, 1, UUID.randomUUID());
                    return true;
                })).hasCauseInstanceOf(IllegalArgumentException.class);
            }
            assertThat(w.status().wallet()).isEqualTo(60_000);
            w.reconcile();
        }
    }

    @Test void restartMidBatchNoWallTimeNoRepeatedInputOrOutput() throws Exception {
        UUID id;
        try (var w = new World()) {
            w.init();
            w.act(FARM, START, 0);
            w.act(BAKERY, START, 0);
            w.tick(43);
            w.act(BAKERY, STOP, 0);
            id = w.firm(BAKERY).batch().id();
        }
        assertThatThrownBy(() -> SqliteDatabase.open(dir.resolve("world.sqlite"))).isInstanceOf(SqliteFailure.class);
        try (var w = new World()) {
            assertThat(w.status().tick()).isEqualTo(43);
            assertThat(w.firm(BAKERY).batch().id()).isEqualTo(id);
            w.tick(16);
            assertThat(w.firm(BAKERY).firm().costs().wages()).isZero();
            w.tick(1);
            w.tick(80);
            assertThat(w.firm(BAKERY).batch()).isNull();
            assertThat(w.firm(BAKERY).firm().costs().purchases()).isEqualTo(1200);
            assertThat(w.firm(BAKERY).firm().costs().wages()).isEqualTo(800);
            assertThat(w.firm(BAKERY).firm().costs().revenue()).isEqualTo(2600);
            assertThat(w.firm(BAKERY).wheat()).isZero();
        }
    }

    @Test void realLossEventuallyStopsBakeryWithoutUnfundedWages() throws Exception {
        try (var w = new World()) {
            w.init();
            w.act(BAKERY, PRICE, 1);
            w.act(FARM, START, 0);
            w.act(BAKERY, START, 0);
            w.tick(600);
            var r = w.firm(BAKERY);
            assertThat(r.cash().total()).isEqualTo(100);
            assertThat(r.firm().costs().profit()).isEqualTo(-19_900);
            assertThat(r.batch()).isNull();
            assertThat(r.firm().plan().reason()).contains("工资资金不足");
            assertThat(r.distributable()).isZero();
            assertThat(w.firm(FARM).wheat()).isEqualTo(FARM.capacity);
            assertThat(w.status().employed()).isZero();
        }
    }

    @Test void manualPurchaseRejectsOverLimitReplaysAndRollsBackWithOuterFailure() throws Exception {
        try (var w = new World()) {
            w.init();
            w.act(FARM, START, 0);
            w.tick(40);
            assertThatThrownBy(() -> w.act(BAKERY, BUY, 39)).hasCauseInstanceOf(IllegalArgumentException.class);
            UUID id = UUID.randomUUID();
            assertThatThrownBy(() -> w.call(tx -> {
                w.game.act(tx, alice, BAKERY, BUY, 40, id);
                throw new IllegalStateException("abort after settlement");
            })).hasCauseInstanceOf(IllegalStateException.class);
            assertThat(w.firm(FARM).wheat()).isEqualTo(30);
            assertThat(w.firm(BAKERY).cash().total()).isEqualTo(20_000);
            for (int i = 0; i < 2; i++) w.call(tx -> w.game.act(tx, alice, BAKERY, BUY, 40, id));
            assertThatThrownBy(() -> w.call(tx -> w.game.act(tx, alice, BAKERY, BUY, 41, id)))
                    .hasCauseInstanceOf(IllegalArgumentException.class);
            assertThat(w.firm(BAKERY).wheat()).isEqualTo(30);
            w.reconcile();
        }
    }

    @Test void revokedManagementAndPausedClockStillAllowAuthorizedQueries() throws Exception {
        try (var w = new World()) {
            w.init();
            w.clock.pause(true).get(5, TimeUnit.SECONDS);
            w.act(FARM, START, 0);
            assertThat(w.firm(FARM).batch()).isNull();
            assertThat(w.status().tick()).isZero();
            assertThatThrownBy(() -> w.clock.advance(new EconomicDuration(20)).get(5, TimeUnit.SECONDS))
                    .hasCauseInstanceOf(java.util.concurrent.RejectedExecutionException.class);
            w.clock.pause(false).get(5, TimeUnit.SECONDS);
            w.tick(PERIOD);
            UUID firm = w.firm(FARM).firm().actor;
            w.call(tx -> {
                var grant = w.db.currentWrite().query("""
                        SELECT id FROM m1_actor_grant WHERE actor=? AND player=? AND permission='MANAGE_PRODUCTION'
                        """, row -> UUID.fromString(row.getString(1)), firm.toString(), alice.toString()).getFirst();
                w.actors.revoke(tx, SystemUse.AUTHORITY_ADMINISTRATION, grant, "test revocation", UUID.randomUUID());
                return true;
            });
            assertThatThrownBy(() -> w.act(FARM, PRICE, 1)).hasCauseInstanceOf(IllegalArgumentException.class);
            assertThat(w.firm(FARM).firm().plan().quote()).isEqualTo(40);
        }
    }

    @Test void restrictedLastRecipientRollsBackWholeDividendAndCanRetry() throws Exception {
        try (var w = new World()) {
            w.init();
            w.partner();
            w.act(BAKERY, RAISE, 0);
            w.call(tx -> w.game.act(tx, bob, BAKERY, INVEST, 0, UUID.randomUUID()));
            w.act(FARM, START, 0);
            w.act(BAKERY, START, 0);
            w.tick(40);
            w.act(BAKERY, STOP, 0);
            w.tick(20);
            UUID recipient = w.call(tx -> w.game.report(tx, bob, BAKERY)).mine().owner();
            UUID id = UUID.randomUUID();
            for (boolean restricted : new boolean[]{true, false}) {
                w.call(tx -> {
                    w.actors.restrict(tx, SystemUse.RESTRICTION, recipient, restricted, "test", UUID.randomUUID());
                    return true;
                });
                if (restricted) {
                    assertThatThrownBy(() -> w.call(tx -> w.game.act(tx, alice, BAKERY, DIVIDEND, 10, id)))
                            .hasCauseInstanceOf(IllegalArgumentException.class);
                    assertThat(w.firm(BAKERY).mine().dividends()).isZero();
                    assertThat(w.status().wallet()).isEqualTo(60_000);
                    assertThat(w.firm(BAKERY).cash().total()).isEqualTo(30_600);
                }
            }
            w.call(tx -> w.game.act(tx, alice, BAKERY, DIVIDEND, 10, id));
            w.reconcile();
        }
    }

    @Test void onboardingAndSubscriptionRejectUnfundedOrDuplicatePurchases() throws Exception {
        try (var w = new World()) {
            w.init();
            w.call(tx -> w.game.invite(tx, alice, bob));
            assertThatThrownBy(() -> w.call(tx -> w.game.market(tx, bob))).hasCauseInstanceOf(IllegalArgumentException.class);
            w.call(tx -> w.game.join(tx, bob));
            w.act(FARM, RAISE, 0);
            UUID recipient = w.firm(FARM).mine().owner();
            UUID owner = w.call(tx -> w.actors.personal(tx, bob, UUID.randomUUID()).id());
            w.call(tx -> {
                w.funds.transfer(tx, bob, owner, recipient, PLAYER, UUID.randomUUID());
                return true;
            });
            assertThatThrownBy(() -> w.call(tx -> w.game.act(tx, bob, FARM, INVEST, 0, UUID.randomUUID())))
                    .hasCauseInstanceOf(IllegalArgumentException.class);
            assertThat(w.firm(FARM).shares()).hasSize(1);
            assertThat(w.firm(FARM).firm().plan().offering()).isTrue();
            assertThat(w.firm(FARM).cash().total()).isEqualTo(20_000);
            w.reconcile();
        }
    }

    @Test void ordinaryWorldCannotBeOpenedAsPrototypeOrMutated() {
        var file = dir.resolve("ordinary.sqlite");
        try (var ignored = SqliteDatabase.open(file)) {
            assertThat(file).exists();
        }
        assertThatThrownBy(() -> SqliteDatabase.openPrototype(file)).isInstanceOf(SqliteFailure.class);
        try (var db = SqliteDatabase.open(file)) {
            int tables = db.read(scope -> scope.query("SELECT name FROM sqlite_schema WHERE name LIKE 'p01_%'",
                    row -> row.getString(1)).size());
            assertThat(tables).isZero();
        }
    }

    @Test void sustainedOperationHonorsBudgetsRoundingAndPayrollBeforeDividends() throws Exception {
        try (var w = new World()) {
            w.init();
            w.act(FARM, START, 0);
            w.act(BAKERY, START, 0);
            w.tick(60);
            assertThat(w.firm(BAKERY).firm().costs().profit()).isEqualTo(600);
            assertThat(w.firm(BAKERY).distributable()).isZero();
            w.tick(1200);
            var r = w.status().region();
            assertThat(r.purchased()).isBetween(1L, 9L);
            assertThat(r.spending()).isEqualTo(r.purchased() * BAKERY.quote);
            assertThat(w.status().employed()).isBetween(0, POPULATION);
            assertThat(w.firm(BAKERY).bread()).isBetween(0L, 100L);
            w.reconcile();
        }
    }

    @Test void priceShockAndLimitedDemandLeaveRealUnsoldGoods() throws Exception {
        try (var w = new World()) {
            w.init();
            w.act(FARM, START, 0);
            w.act(BAKERY, START, 0);
            w.act(FARM, PRICE, 41);
            w.act(BAKERY, PRICE, 100_000);
            w.tick(40);
            assertThat(w.firm(BAKERY).batch()).isNull();
            assertThat(w.firm(BAKERY).firm().plan().reason()).isEqualTo("麦价高于采购上限");
            w.act(BAKERY, LIMIT, 41);
            w.tick(40);
            assertThat(w.status().region().purchased()).isZero();
            assertThat(w.firm(BAKERY).bread()).isEqualTo(10);
            assertThat(w.firm(BAKERY).firm().costs().finished()).isEqualTo(2030);
        }
    }

    @Test void ownershipPlacementInvalidationAndWearSurviveRestart() throws Exception {
        integrated = true;
        var site = new Site(4, 64, 5, FARM);
        var id = UUID.randomUUID();
        try (var w = new World()) {
            w.init();
            for (int i = 0; i < 2; i++) {
                int firm = w.call(tx -> w.game.found(tx, bob, "B", FARM, 20, 0, id));
                assertThat(firm).isEqualTo(3);
                w.call(tx -> w.game.equipment(tx, bob, 3, KIT, 0, null, id));
            }
            assertThatThrownBy(() -> w.call(tx -> w.game.equipment(tx, alice, 3, KIT, 0, null, id)))
                    .hasCauseInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> w.call(tx -> w.game.equipment(tx, bob, 3, INSTALL, 1, site, UUID.randomUUID())))
                    .hasCauseInstanceOf(IllegalArgumentException.class);
            w.sites.add(site);
            w.call(tx -> w.game.equipment(tx, bob, 3, INSTALL, 1, site, UUID.randomUUID()));
            assertThatThrownBy(() -> w.call(tx -> w.game.equipment(tx, bob, 3, INSTALL, 1, site, UUID.randomUUID())))
                    .hasCauseInstanceOf(IllegalArgumentException.class);
            w.call(tx -> w.game.act(tx, bob, 3, START, 0, UUID.randomUUID()));
            w.tick(PERIOD);
        }
        try (var w = new World()) {
            w.tick(PERIOD);
            Prototype.Report held = w.call(tx -> w.game.report(tx, bob, 3));
            assertThat(held.wheat()).isZero();
            assertThat(held.cash().reserved()).isZero();
            assertThat(held.batch()).isNull();
            assertThat(held.firm().costs().loss()).isEqualTo(FARM.payroll);
            assertThat(w.status().employed()).isZero();
            w.sites.add(site);
            w.call(tx -> w.game.act(tx, bob, 3, STOP, 0, UUID.randomUUID()));
            w.tick(PERIOD);
            Prototype.Report done = w.call(tx -> w.game.report(tx, bob, 3));
            assertThat(done.wheat()).isZero();
            assertThat(done.cash().total()).isEqualTo(20000 - KIT_COST - FARM.payroll);
            w.call(tx -> w.game.equipment(tx, bob, 3, REMOVE, 1, null, UUID.randomUUID()));
            w.tick(84 * PERIOD);
            w.call(tx -> w.game.equipment(tx, bob, 3, INSTALL, 1, site, UUID.randomUUID()));
            int health = w.call(tx -> w.game.machines().getFirst().health());
            assertThat(health).isEqualTo(100);
        }
    }

    int startLine(World w, Sector sector, Site site) throws Exception {
        int number = w.call(tx -> w.game.found(tx, bob, sector.name() + site.x(), sector, 20, district(site.x(), site.z()), UUID.randomUUID()));
        w.sites.add(site);
        String id = w.call(tx -> w.game.equipment(tx, bob, number, KIT, 0, null, UUID.randomUUID()));
        w.call(tx -> w.game.equipment(tx, bob, number, INSTALL, Integer.parseInt(id.substring(1)), site, UUID.randomUUID()));
        w.call(tx -> w.game.act(tx, bob, number, START, 0, UUID.randomUUID()));
        return number;
    }

    @Test void twoInputChainRequiresRealGoodsAndCapitalConversionIsAtomic() throws Exception {
        integrated = true;
        try (var w = new World()) {
            w.init();
            int mine = startLine(w, MINE, new Site(1, 70, 0, MINE));
            startLine(w, MILL, new Site(2, 70, 0, MILL));
            int works = startLine(w, WORKS, new Site(3, 70, 0, WORKS));
            w.tick(PERIOD * 2);
            long ore = w.call(tx -> w.game.available(w.game.companies().get(2), ORE));
            assertThat(ore).isEqualTo(MINE.output);
            startLine(w, PIT, new Site(4, 70, 0, PIT));
            w.tick(4 * PERIOD);
            UUID request = UUID.randomUUID();
            assertThatThrownBy(() -> w.call(tx -> w.game.order(tx, bob, mine, works, 1, WORKS.quote - 1, request)))
                    .hasCauseInstanceOf(IllegalArgumentException.class);
            for (int i = 0; i < 2; i++) w.call(tx -> w.game.order(tx, bob, mine, works, 1, WORKS.quote, request));
            w.call(tx -> {
                assertThat(w.game.machines()).hasSize(5);
                assertThat(w.game.history(0, TOOL, 10)).hasSize(1);
                assertThat(w.game.available(w.game.companies().get(2), TOOL)).isZero();
                assertThat(w.game.report(tx, bob, works).firm().costs().profit()).isEqualTo(650);
                return true;
            });
            w.reconcile();
        }
    }

    @Test void landedPriceInTransitReservationAndArrivalAcrossRestart() throws Exception {
        integrated = true;
        var site = new Site(200, 68, 2, BAKERY);
        var ticket = UUID.randomUUID();
        try (var w = new World()) {
            w.init();
            startLine(w, BAKERY, site);
            w.act(FARM, START, 0);
            w.tick(PERIOD * 2);
            assertThatThrownBy(() -> w.call(tx -> w.game.order(tx, bob, 3, 1, 30, 42, ticket)))
                    .hasCauseInstanceOf(IllegalArgumentException.class);
            for (int i = 0; i < 2; i++) w.call(tx -> w.game.order(tx, bob, 3, 1, 30, 43, ticket));
            w.call(tx -> {
                var r = w.game.report(tx, bob, 3);
                assertThat(r.wheat()).isZero();
                assertThat(r.batch()).isNull();
                assertThat(w.game.cargo()).hasSize(1);
                assertThat(w.game.cargo().getFirst().landed()).isEqualTo(1290);
                assertThat(w.game.history(2, BREAD, 1)).isEmpty();
                assertThat(w.game.indicators()).hasSize(3);
                return true;
            });
            w.reconcile();
        }
        try (var w = new World()) {
            w.sites.add(site);
            w.tick(PERIOD);
            w.call(tx -> {
                assertThat(w.game.cargo()).isEmpty();
                var b = w.game.report(tx, bob, 3).batch();
                assertThat(b.inputCost()).isEqualTo(1290);
                assertThat(b.payroll()).isEqualTo(680);
                return true;
            });
            w.call(tx -> w.game.act(tx, bob, 3, PRICE, 295, UUID.randomUUID()));
            w.tick(PERIOD);
            w.call(tx -> {
                assertThat(w.game.history(2, BREAD, 1).getFirst().price()).isEqualTo(295);
                assertThat(w.game.history(0, BREAD, 1)).isEmpty();
                assertThat(w.game.indicators().get(2).local().purchased()).isPositive();
                return true;
            });
        }
    }

    @Test void exchangePriceTimePriorityPartialFillsRecoveryRightsAndConservation() throws Exception {
        integrated = true;
        UUID charlie = UUID.randomUUID(), ticket = UUID.randomUUID();
        try (var w = new World()) {
            w.init();
            w.call(tx -> w.game.login(tx, charlie));
            assertThatThrownBy(() -> w.trade(bob, LIST, 0, 0)).hasCauseInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> w.trade(alice, ASK, 1, 800)).hasCauseInstanceOf(IllegalArgumentException.class);
            w.trade(alice, LIST, 0, 0);
            w.act(BAKERY, RAISE, 0);
            w.call(tx -> w.game.act(tx, bob, BAKERY, INVEST, 0, UUID.randomUUID()));
            w.act(BAKERY, RAISE, 0);
            w.act(BAKERY, INVEST, 0);
            assertThat(w.firm(BAKERY).cash().total()).isEqualTo(40000);
            w.trade(alice, ASK, 5, 1200);
            w.trade(bob, ASK, 3, 1200);
            assertThatThrownBy(() -> w.trade(alice, BID, 1, 1200)).hasCauseInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> w.trade(bob, ASK, 8, 1201)).hasCauseInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> w.call(tx -> w.game.exchange(tx, bob, 2, GIVE, 8, 0, charlie, UUID.randomUUID())))
                    .hasCauseInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> w.call(tx -> {
                w.game.exchange(tx, charlie, 2, BID, 6, 1300, null, ticket);
                throw new IllegalStateException("rollback");
            })).hasCauseInstanceOf(IllegalStateException.class);
            for (int i = 0; i < 2; i++) w.call(tx -> w.game.exchange(tx, charlie, 2, BID, 6, 1300, null, ticket));
            w.call(tx -> {
                var buyer = w.game.report(tx, charlie, BAKERY);
                assertThat(w.funds.account(buyer.mine().owner()).available()).isEqualTo(PLAYER - 7200);
                assertThat(buyer.mine().basis()).isEqualTo(7200);
                assertThat(w.game.fills(buyer.firm())).hasSize(2);
                assertThat(w.game.book(buyer.firm()).getFirst().remaining()).isEqualTo(2);
                return true;
            });
            assertThat(w.firm(BAKERY).mine().realized()).isEqualTo(1000);
            assertThatThrownBy(() -> w.trade(charlie, BID, 999, 1000)).hasCauseInstanceOf(IllegalArgumentException.class);
            w.trade(charlie, BID, 4, 1100);
            w.reconcile();
        }
        try (var w = new World()) {
            w.trade(alice, ASK, 1, 900);
            long bid = w.call(tx -> {
                var r = w.game.report(tx, charlie, BAKERY);
                var b = w.game.book(r.firm()).getFirst();
                assertThat(b.remaining()).isEqualTo(3);
                assertThat(w.funds.account(r.mine().owner()).reserved()).isEqualTo(3300);
                assertThat(w.game.fills(r.firm()).getFirst().price()).isEqualTo(1100);
                return b.id();
            });
            assertThatThrownBy(() -> w.trade(alice, CANCEL, bid, 0)).hasCauseInstanceOf(IllegalArgumentException.class);
            w.trade(charlie, CANCEL, bid, 0);
            assertThatThrownBy(() -> w.trade(charlie, CANCEL, bid, 0)).hasCauseInstanceOf(IllegalArgumentException.class);
            w.call(tx -> w.game.exchange(tx, alice, 2, GIVE, 24, 0, charlie, UUID.randomUUID()));
            w.act(BAKERY, RAISE, 0);
            assertThatThrownBy(() -> w.act(BAKERY, INVEST, 0)).hasCauseInstanceOf(IllegalArgumentException.class);
            long proposal = w.call(tx -> w.game.proposals(2).getFirst().id());
            w.trade(charlie, APPROVE, proposal, 0);
            w.act(BAKERY, INVEST, 0);
            assertThatThrownBy(() -> w.call(tx -> w.game.act(tx, charlie, BAKERY, START, 0, UUID.randomUUID())))
                    .hasCauseInstanceOf(IllegalArgumentException.class);
            w.call(tx -> {
                var r = w.game.report(tx, charlie, BAKERY);
                assertThat(w.funds.account(r.mine().owner()).reserved()).isZero();
                assertThat(r.shares().stream().mapToLong(Share::units).sum()).isEqualTo(50);
                assertThat(r.shares().stream().mapToLong(Share::capital).sum()).isEqualTo(50000);
                assertThat(r.cash().total()).isEqualTo(50000);
                assertThat(r.mine().units()).isEqualTo(31);
                return true;
            });
            w.reconcile();
        }
    }

    @Test void threeDaysWithFreightFinancingThinDemandAndSecurities() throws Exception {
        integrated = true;
        try (var w = new World()) {
            w.init();
            w.act(BAKERY, RAISE, 0);
            w.call(tx -> w.game.act(tx, bob, BAKERY, INVEST, 0, UUID.randomUUID()));
            w.trade(alice, LIST, 0, 0);
            w.trade(alice, ASK, 4, 1100);
            w.trade(bob, BID, 3, 1200);
            w.act(FARM, START, 0);
            w.act(BAKERY, START, 0);
            w.tick(PERIOD * 2);
            w.act(BAKERY, STOP, 0);
            w.tick(PERIOD);
            w.act(BAKERY, DIVIDEND, 10);
            var remote = new Site(165, 64, 20, BAKERY);
            startLine(w, BAKERY, remote);
            w.call(tx -> w.game.order(tx, bob, 3, 1, 30, 43, UUID.randomUUID()));
            w.call(tx -> w.game.act(tx, bob, 3, PRICE, 280, UUID.randomUUID()));
            w.act(BAKERY, START, 0);
            w.tick(1200 - PERIOD * 3);
            for (int day = 1; day <= 3; day++) {
                if (day == 2) w.act(BAKERY, PRICE, MAX_QUOTE);
                if (day == 3) w.act(BAKERY, PRICE, 260);
                if (day > 1) w.tick(1200);
                var market = w.status();
                var farm = w.firm(FARM);
                var bakery = w.firm(BAKERY);
                w.call(tx -> {
                    var east = w.game.indicators().get(2);
                    var last = w.game.history(2, BREAD, 1).getFirst();
                    assertThat(last.price()).isEqualTo(280);
                    assertThat(w.game.history(0, BREAD, 1).getFirst().price()).isEqualTo(260);
                    assertThat(w.game.fills(bakery.firm())).hasSize(1);
                    System.out.printf("tick=%d centralSavings=%d eastSavings=%d wheat=%d bread=%d "
                            + "farmCash=%d bakeryCash=%d profit=%d founder=%d remoteHealth=%d%n",
                            market.tick(), market.residents(), east.savings(), farm.wheat(), bakery.bread(),
                            farm.cash().total(), bakery.cash().total(), bakery.firm().costs().profit(),
                            market.wallet(), w.game.machines().getFirst().health());
                    return true;
                });
                if (day == 2) assertThat(bakery.bread()).isPositive();
            }
        }
    }

    @Test void finiteAdmissionAndAdditionalLineCannotReuseTheSameLocation() throws Exception {
        integrated = true;
        try (var w = new World()) {
            w.init();
            Site origin = new Site(1, 65, 0, FARM);
            int firm = startLine(w, FARM, origin);
            w.call(tx -> w.game.equipment(tx, bob, firm, KIT, 0, null, UUID.randomUUID()));
            assertThatThrownBy(() -> w.call(tx -> w.game.equipment(tx, bob, firm, INSTALL, 2, origin, UUID.randomUUID())))
                    .hasCauseInstanceOf(IllegalArgumentException.class);
            Site other = new Site(2, 65, 0, FARM);
            w.sites.add(other);
            w.call(tx -> w.game.equipment(tx, bob, firm, INSTALL, 2, other, UUID.randomUUID()));
            w.tick(PERIOD * 2);
            Prototype.Report report = w.call(tx -> w.game.report(tx, bob, firm));
            assertThat(report.wheat()).isEqualTo(2 * FARM.output);
            assertThat(report.cash().reserved()).isEqualTo(2 * FARM.payroll);
            for (int i = 2; i < PLAYERS; i++) w.call(tx -> w.game.login(tx, UUID.randomUUID()));
            assertThatThrownBy(() -> w.call(tx -> w.game.login(tx, UUID.randomUUID())))
                    .hasCauseInstanceOf(IllegalArgumentException.class);
            w.reconcile();
        }
    }

    @Test void statisticsUseCommittedPeriodsAndRealSales() throws Exception {
        integrated = true;
        try (var w = new World()) {
            w.init();
            w.act(FARM, START, 0);
            w.act(BAKERY, START, 0);
            w.tick(2 * PERIOD);
            w.call(tx -> {
                var x = w.game.operations(1, 0);
                assertThat(x.unitCost()).isEqualTo("0.30");
                assertThat(x.unitMargin()).isEqualTo("0.10");
                assertThat(x.utilization()).isEqualTo("100.00%");
                assertThat(x.change()).isEqualTo(w.game.report(tx, alice, 1).wheat());
                assertThat(w.game.operations(1, 1).unitMargin()).isEqualTo("—");
                return true;
            });
        }
    }


    @Test void nextBatchRespectsFloorAndTargetAndHonoursExistingPayroll() throws Exception {
        integrated = true;
        try (var w = new World()) {
            w.init();
            w.act(FARM, START, 0);
            w.tick(PERIOD);
            assertThatThrownBy(() -> w.call(tx -> w.game.configure(tx, bob, 1, Setting.FULL, 0, UUID.randomUUID())))
                    .hasCauseInstanceOf(IllegalArgumentException.class);
            w.call(tx -> w.game.configure(tx, alice, 1, Setting.TARGET, 25, UUID.randomUUID()));
            w.tick(PERIOD);
            assertThat(w.firm(FARM).firm().plan().reason()).isEqualTo("At target");
            assertThat(w.firm(FARM).firm().costs().wages()).isEqualTo(FARM.payroll);
            w.call(tx -> w.game.configure(tx, alice, 1, Setting.CAPPED, 1, UUID.randomUUID()));
            w.call(tx -> w.game.configure(tx, alice, 1, Setting.FLOOR, 19000, UUID.randomUUID()));
            w.tick(PERIOD);
            assertThat(w.firm(FARM).firm().plan().reason()).isEqualTo("Cash floor");
        }
    }


    @Test void equalPricedFarmsShareFourPurchasesThenCheaperOfferWins() throws Exception {
        integrated = true;
        try (var w = new World()) {
            w.init();
            startLine(w, FARM, new Site(6, 70, 0, FARM));
            w.act(FARM, START, 0);
            w.act(BAKERY, START, 0);
            w.tick(5 * PERIOD);
            w.call(tx -> {
                assertThat(w.game.operations(1, -1).sold()).isEqualTo(60);
                assertThat(w.game.operations(3, -1).sold()).isEqualTo(60);
                return true;
            });
            w.act(FARM, PRICE, 10);
            w.tick(PERIOD);
            long margin = w.call(tx -> w.game.operations(1, -1).margin());
            assertThat(margin).isZero();
        }
    }


    @Test void householdDemandIsBoundedByGoodsWealthAndIncome() throws Exception {
        integrated = true;
        try (var w = new World()) {
            w.init();
            startLine(w, PIT, new Site(5, 65, 1, PIT));
            w.tick(2 * PERIOD);
            w.call(tx -> {
                assertThat(w.game.demand()).hasSize(9);
                var heat = w.game.demand().stream().filter(x -> x.district() == 0 && x.tier() == Tier.COMFORT)
                        .findFirst().orElseThrow();
                assertThat(heat.bought()).isEqualTo(3);
                assertThat(heat.unmet()).isZero();
                assertThat(w.game.market(tx, alice).residents()).isEqualTo(WEALTH / 2 + 300 - heat.spent());
                assertThat(w.game.demand()).allSatisfy(x -> assertThat(x.spent()).isBetween(0L, x.budget()));
                assertThat(budget(1,9)).isZero();
                assertThat(budget(0,2370)).isEqualTo(237);
                return true;
            });
        }
    }


    @Test void idleNeverRestoresOrDegradesCapacity() throws Exception {
        integrated = true;
        try (var w = new World()) {
            w.init();
            int f = startLine(w, FARM, new Site(2, 65, 1, FARM));
            for (int rounds : new int[]{83,84,160}) {
                w.call(tx -> w.game.act(tx,bob,f,STOP,0,UUID.randomUUID()));
                w.tick(rounds * PERIOD);
                w.call(tx -> w.game.act(tx,bob,f,START,0,UUID.randomUUID()));
                w.tick(PERIOD);
                assertThat(w.call(tx -> w.game.report(tx,bob,f)).batch().output()).isEqualTo(30);
                int health = w.call(tx -> w.game.machines().getFirst().health());
                assertThat(health).isEqualTo(100);
            }
            w.call(tx -> {
                w.game.act(tx,bob,f,STOP,0,UUID.randomUUID());
                return w.db.currentWrite().update("UPDATE p06_machine SET health=25,credit=0 WHERE id=1");
            });
            w.tick(160 * PERIOD);
            int health = w.call(tx -> w.game.machines().getFirst().health());
            assertThat(health).isEqualTo(25);
            w.call(tx -> w.game.act(tx,bob,f,START,0,UUID.randomUUID()));
            w.tick(3 * PERIOD);
            assertThat(w.call(tx -> w.game.report(tx,bob,f)).batch()).isNull();
            w.tick(PERIOD);
            assertThat(w.call(tx -> w.game.report(tx,bob,f)).batch()).isNotNull();
        }
    }

    @Test void retiredCapitalCannotBeReusedOrRefunded() throws Exception {
        integrated = true;
        try (var w = new World()) {
            w.init();
            int f = startLine(w, FARM, new Site(7, 70, 0, FARM));
            w.tick(PERIOD);
            assertThatThrownBy(() -> w.call(tx -> w.game.equipment(tx, bob, f, REMOVE, 1, null, UUID.randomUUID())))
                    .hasCauseInstanceOf(IllegalArgumentException.class);
            w.call(tx -> w.game.act(tx, bob, f, STOP, 0, UUID.randomUUID()));
            w.tick(PERIOD);
            w.call(tx -> w.game.equipment(tx, bob, f, REMOVE, 1, null, UUID.randomUUID()));
            UUID ticket = UUID.randomUUID();
            for (int i = 0; i < 2; i++) w.call(tx -> w.game.equipment(tx, bob, f, RETIRE, 1, null, ticket));
            var report = w.call(tx -> w.game.report(tx, bob, f));
            assertThat(report.firm().costs().profit()).isEqualTo(-KIT_COST);
            assertThat(report.cash().total()).isEqualTo(20000 - KIT_COST - FARM.payroll);
            String next = w.call(tx -> w.game.equipment(tx, bob, f, KIT, 0, null, UUID.randomUUID()));
            assertThat(next).isEqualTo("#2");
            w.reconcile();
        }
    }


    @Test void takeoverNeedsSnapshotResolutionAndRevokesManagerOnCommit() throws Exception {
        integrated = true;
        long proposal;
        try (var w = new World()) {
            w.init();
            w.partner();
            w.trade(alice, LIST, 0, 0);
            w.trade(alice, ASK, 10, 500);
            w.trade(bob, BID, 10, 500);
            w.call(tx -> w.game.govern(tx, bob, 2, Motion.APPOINT, 0, bob, UUID.randomUUID()));
            proposal = w.call(tx -> w.game.proposals(2).getFirst().id());
            w.trade(alice, ASK, 10, 500);
            w.trade(bob, BID, 10, 500);
            assertThatThrownBy(() -> w.trade(bob, APPROVE, proposal, 0)).hasCauseInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> w.call(tx -> w.game.act(tx, bob, 2, START, 0, UUID.randomUUID())))
                    .hasCauseInstanceOf(IllegalArgumentException.class);
            w.reconcile();
        }
        try (var w = new World()) {
            w.trade(alice, APPROVE, proposal, 0);
            assertThatThrownBy(() -> w.act(BAKERY, START, 0)).hasCauseInstanceOf(IllegalArgumentException.class);
            w.call(tx -> w.game.act(tx, bob, 2, START, 0, UUID.randomUUID()));
            w.call(tx -> w.game.govern(tx, bob, 2, Motion.DISMISS, 0, null, UUID.randomUUID()));
            assertThatThrownBy(() -> w.call(tx -> w.game.act(tx, bob, 2, STOP, 0, UUID.randomUUID())))
                    .hasCauseInstanceOf(IllegalArgumentException.class);
            w.reconcile();
        }
    }


    @Test void transferredEquipmentRetainsAgeIdentityAndCannotBeUsedInTransit() throws Exception {
        integrated = true;
        Site destination = new Site(180, 70, 0, FARM);
        try (var w = new World()) {
            w.init();
            int source = startLine(w, FARM, new Site(1, 70, 0, FARM));
            w.call(tx -> w.game.equipment(tx, bob, source, REMOVE, 1, null, UUID.randomUUID()));
            w.call(tx -> w.game.found(tx, bob, "East", FARM, 20, 2, UUID.randomUUID()));
            w.tick(84 * PERIOD);
            UUID request = UUID.randomUUID();
            for (int i = 0; i < 2; i++) w.call(tx -> w.game.relocate(tx, bob, source, 4, 1, request));
            w.sites.add(destination);
            assertThatThrownBy(() -> w.call(tx -> w.game.equipment(tx, bob, 4, INSTALL, 1, destination, UUID.randomUUID())))
                    .hasCauseInstanceOf(IllegalArgumentException.class);
            w.reconcile();
        }
        try (var w = new World()) {
            w.sites.add(destination);
            w.tick(PERIOD);
            w.call(tx -> w.game.equipment(tx, bob, 4, INSTALL, 1, destination, UUID.randomUUID()));
            var m = w.call(tx -> w.game.machines().getFirst());
            assertThat(m.cost()).isEqualTo(KIT_COST);
            assertThat(m.health()).isEqualTo(100);
            assertThat(m.company()).isEqualTo(4);
        }
    }

    @Test void importedMachineConsumesReservedGoodsOnceAndAddsOnlyOneAsset() throws Exception {
        integrated = true;
        try (var w = new World()) {
            w.init();
            startLine(w, MINE, new Site(1, 70, 0, MINE));
            startLine(w, MILL, new Site(2, 70, 0, MILL));
            int works = startLine(w, WORKS, new Site(3, 70, 0, WORKS));
            startLine(w, PIT, new Site(4, 70, 0, PIT));
            int east = startLine(w, FARM, new Site(250, 70, 0, FARM));
            w.tick(5 * PERIOD);
            var request = UUID.randomUUID();
            for (int i = 0; i < 2; i++)
                w.call(tx -> w.game.order(tx, bob, east, works, 1, WORKS.quote + FREIGHT, request));
            w.reconcile();
            w.call(tx -> {
                assertThat(w.game.machines()).hasSize(5);
                assertThat(w.game.cargo()).hasSize(1);
                return true;
            });
            w.tick(PERIOD);
            w.call(tx -> {
                assertThat(w.game.machines()).hasSize(6);
                assertThat(w.game.machines().getLast().cost()).isEqualTo(WORKS.quote + FREIGHT);
                assertThat(w.game.cargo()).isEmpty();
                return true;
            });
        }
    }

    @Test void automaticImportsPayFreightAndStartOnlyAfterDelivery() throws Exception {
        integrated = true;
        try (var w = new World()) {
            w.init();
            int bakery = startLine(w, BAKERY, new Site(150, 64, 0, BAKERY));
            w.act(FARM, START, 0);
            w.call(tx -> w.game.configure(tx, bob, bakery, Setting.IMPORT, 0, UUID.randomUUID()));
            w.call(tx -> w.game.act(tx, bob, bakery, LIMIT, 43, UUID.randomUUID()));
            w.tick(2 * PERIOD);
            assertThat(w.call(tx -> w.game.report(tx, bob, bakery)).batch()).isNull();
            w.tick(PERIOD);
            assertThat(w.call(tx -> w.game.report(tx, bob, bakery)).batch().inputCost()).isEqualTo(1290);
        }
    }


    @Test void shareholderDeadlockExpiresAndStaleVoteCannotPassNewProposal() throws Exception {
        integrated = true;
        try (var w = new World()) {
            w.init();
            w.partner();
            w.call(tx -> w.game.exchange(tx, alice, 2, GIVE, 10, 0, bob, UUID.randomUUID()));
            w.act(BAKERY, RAISE, 0);
            long first = w.call(tx -> w.game.proposals(2).getFirst().id());
            w.tick(BALLOT_PERIOD);
            assertThatThrownBy(() -> w.trade(bob, APPROVE, first, 0)).hasCauseInstanceOf(IllegalArgumentException.class);
            w.act(BAKERY, RAISE, 0);
            assertThatThrownBy(() -> w.trade(bob, APPROVE, first, 0)).hasCauseInstanceOf(IllegalArgumentException.class);
            long second = w.call(tx -> w.game.proposals(2).getFirst().id());
            w.call(tx -> w.game.govern(tx, bob, 2, Motion.REJECT, second, null, UUID.randomUUID()));
            assertThat(w.firm(BAKERY).firm().plan().offering()).isFalse();
            var latest = w.call(tx -> w.game.proposals(2).getFirst());
            assertThat(latest.status()).isEqualTo("REJECTED");
        }
    }


    @Test void tierIsAuthorizedDurableAndDoesNotRepriceActiveLabour() throws Exception {
        integrated = true;
        UUID key = UUID.randomUUID();
        try (var w = new World()) {
            w.init();
            w.act(FARM, START, 0);
            w.tick(PERIOD);
            assertThatThrownBy(() -> w.call(tx -> w.game.wage(tx,bob,1,5,key))).hasCauseInstanceOf(IllegalArgumentException.class);
            for (int invalid : new int[]{0,6,999})
                assertThatThrownBy(() -> w.call(tx -> w.game.wage(tx,alice,1,invalid,key))).hasCauseInstanceOf(IllegalArgumentException.class);
            w.call(tx -> w.game.wage(tx,alice,1,5,key));
            assertThat(w.firm(FARM).batch().payroll()).isEqualTo(900);
        }
        try (var w = new World()) {
            w.call(tx -> w.game.wage(tx,alice,1,5,key));
            w.tick(PERIOD);
            assertThat(w.firm(FARM).batch().payroll()).isEqualTo(1080);
            assertThat(w.firm(FARM).firm().costs().wages()).isEqualTo(900);
        }
    }


    @Test void residentsOwnRealLimitedLinesAndSettleOnlyOnce() throws Exception {
        integrated = true;
        try (var w = new World()) {
            w.live();
            assertThat(w.status().residents()).isEqualTo(10000);
            for (var action : Action.values()) assertThatThrownBy(() ->
                    w.call(tx -> w.game.act(tx,alice,91,action,1,UUID.randomUUID()))).hasCauseInstanceOf(IllegalArgumentException.class);
            for (var action : Command.values()) assertThatThrownBy(() ->
                    w.call(tx -> w.game.exchange(tx,alice,91,action,1,1,bob,UUID.randomUUID()))).hasCauseInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> w.call(tx -> w.game.govern(tx,alice,92,Motion.APPOINT,0,alice,UUID.randomUUID())))
                    .hasCauseInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> w.call(tx -> w.game.wage(tx,alice,91,5,UUID.randomUUID())))
                    .hasCauseInstanceOf(IllegalArgumentException.class);
            w.tick(PERIOD);
            var farm = w.call(tx -> w.game.report(tx,alice,91));
            assertThat(farm.batch().output()).isEqualTo(15);
            assertThat(farm.cash().reserved()).isEqualTo(480);
            w.tick(PERIOD);
            var bakery = w.call(tx -> w.game.report(tx,alice,92));
            assertThat(bakery.batch().input()).isEqualTo(15);
            assertThat(bakery.batch().output()).isEqualTo(5);
            assertThat(w.status().residents()).isEqualTo(10480);
        }
        try (var w = new World()) {
            w.tick(PERIOD);
            assertThat(w.status().region().income()).isEqualTo(960);
            assertThat(w.status().region().purchased()).isEqualTo(5);
            assertThat(w.status().residents()).isEqualTo(10480);
        }
    }


    @Test void actualLabourCompetitionAndReleaseInLiveRegion() throws Exception {
        integrated = true;
        try (var w = new World()) {
            w.live();
            for (int k = 0; k < 2; k++) {
                int f = startLine(w, FARM, new Site(10*k,65,1,FARM));
                for (int line=1; line<4; line++) {
                    Site site = new Site(10*k+line,65,1,FARM);
                    w.sites.add(site);
                    String receipt = w.call(tx -> w.game.equipment(tx,bob,f,KIT,0,null,UUID.randomUUID()));
                    w.call(tx -> w.game.equipment(tx,bob,f,INSTALL,Integer.parseInt(receipt.substring(1)),site,UUID.randomUUID()));
                }
            }
            w.call(tx -> w.game.wage(tx,bob,4,5,UUID.randomUUID()));
            w.tick(PERIOD);
            assertThat(w.call(tx -> w.game.report(tx,bob,4)).batch().workers()).isEqualTo(240);
            assertThat(w.call(tx -> w.game.report(tx,bob,3)).batch().workers()).isEqualTo(120);
            assertThat(w.call(tx -> w.game.report(tx,bob,91)).batch()).isNull();
            w.call(tx -> w.game.wage(tx,bob,4,1,UUID.randomUUID()));
            w.tick(PERIOD);
            assertThat(w.call(tx -> w.game.report(tx,bob,3)).batch().workers()).isEqualTo(240);
            assertThat(w.status().employed()).isLessThanOrEqualTo(400);
            for (int f : new int[]{3,4}) w.call(tx -> w.game.act(tx,bob,f,STOP,0,UUID.randomUUID()));
            w.tick(PERIOD);
            assertThat(w.call(tx -> w.game.report(tx,bob,91)).batch().workers()).isEqualTo(60);
        }
    }


    @Test void stalledBudgetNeverAccumulatesEvenAcrossRestart() throws Exception {
        integrated = true;
        try (var w = new World()) {
            w.init();
            w.act(FARM,START,0);
            w.act(BAKERY,START,0);
            w.act(BAKERY,PRICE,MAX_QUOTE);
            w.tick(4*PERIOD);
            w.act(FARM,STOP,0);
            w.act(BAKERY,STOP,0);
            w.tick(PERIOD);
            assertThat(w.status().residents()).isEqualTo(15400);
            // Each price buys exactly one loaf under the 10% wealth ceiling.
            for (long price : new long[]{1376,1253,1141,1039,946,862,785,714,651,592,540,491,448,407,371,338,308,280,255,233}) {
                w.act(BAKERY,PRICE,price);
                w.tick(PERIOD);
            }
            w.act(BAKERY,PRICE,260);
            w.tick(3 * PERIOD);
            assertThat(w.status().residents()).isEqualTo(2370);
        }
        try (var w = new World()) {
            w.tick(2 * PERIOD);
            assertThat(w.status().residents()).isEqualTo(2370);
            assertThat(w.firm(BAKERY).bread()).isEqualTo(10);
            w.act(BAKERY,PRICE,237);
            w.tick(PERIOD);
            assertThat(w.firm(BAKERY).bread()).isEqualTo(9);
        }
    }


    @Test void residentCapitalCannotBeWithdrawnAndFailedChangesDoNotSurvive() throws Exception {
        integrated = true;
        try (var w = new World()) {
            assertThatThrownBy(() -> w.call(tx -> {
                w.game.initialize(tx,alice,true);
                throw new IllegalStateException("rollback resident ownership");
            })).hasCauseInstanceOf(IllegalStateException.class);
            w.live();
            var r = w.call(tx -> w.game.report(tx,alice,91));
            assertThatThrownBy(() -> w.call(tx -> {
                w.funds.transfer(tx,alice,r.firm().actor,r.mine().owner(),100,UUID.randomUUID());
                return true;
            })).hasCauseInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> w.call(tx -> {
                w.game.wage(tx,alice,1,5,UUID.randomUUID());
                throw new IllegalStateException("rollback wage");
            })).hasCauseInstanceOf(IllegalStateException.class);
            assertThat(w.firm(FARM).firm().wage).isEqualTo(Wage.STANDARD);
            w.reconcile();
        }
    }

    @Test void unsoldOutputCreatesNoWageReferenceOrOverdraft() throws Exception {
        integrated = true;
        try (var w = new World()) {
            w.live();
            w.call(tx -> w.db.currentWrite().update("UPDATE p01_company SET quote=? WHERE number=92",MAX_QUOTE));
            w.tick(BALLOT_PERIOD);
            var r = w.call(tx -> w.game.report(tx,alice,92));
            assertThat(r.firm().costs().revenue()).isZero();
            assertThat(r.bread()).isEqualTo(10);
            assertThat(r.firm().localRate).isZero();
            assertThat(r.cash().reserved()).isZero();
            w.tick(PERIOD);
            assertThat(w.call(tx -> w.game.report(tx,alice,92)).batch()).isNull();
        }
    }

}

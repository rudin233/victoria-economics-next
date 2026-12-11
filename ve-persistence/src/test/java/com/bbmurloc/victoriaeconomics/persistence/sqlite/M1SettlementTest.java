package com.bbmurloc.victoriaeconomics.persistence.sqlite;

import com.bbmurloc.victoriaeconomics.accounting.Accounting;
import com.bbmurloc.victoriaeconomics.accounting.Money;
import com.bbmurloc.victoriaeconomics.actor.ActorService;
import com.bbmurloc.victoriaeconomics.actor.ActorService.*;
import com.bbmurloc.victoriaeconomics.goods.GoodsCatalog;
import com.bbmurloc.victoriaeconomics.inventory.Inventory;
import com.bbmurloc.victoriaeconomics.settlement.Settlement;
import com.bbmurloc.victoriaeconomics.time.EconomicScheduler.Execution;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import static com.bbmurloc.victoriaeconomics.persistence.sqlite.M1LedgerTest.*;
import static org.assertj.core.api.Assertions.*;

class M1SettlementTest {
    @TempDir Path dir;

    @ParameterizedTest
    @CsvSource({
        "INSERT INTO m1_fund_hold,1", "UPDATE m1_account,2", "UPDATE m1_account,3",
        "INSERT INTO m1_stock VALUES,1", "INSERT INTO m1_stock VALUES,2",
        "INSERT INTO m1_settlement,1", "INSERT INTO ve_time_intent,1",
        "INSERT INTO m1_money_entry,3", "INSERT INTO m1_stock_movement,2",
        "UPDATE m1_fund_hold,1", "UPDATE m1_stock_hold,1", "UPDATE m1_trade_offer,1", "INSERT INTO ve_time_effect,1"
    })
    void eachFailedWriteRollsBackTheWholeTrade(String sql, int write) throws Exception {
        var count = new AtomicInteger();
        try (var db = SqliteDatabase.open(dir.resolve("fault.sqlite"), SqliteSchema.current(),
                path -> faulting(SqliteConnections.open(path, false, false), sql, count)); var runtime = runtime(db)) {
            var system = new Services(db);
            Fixture fixture = get(runtime.submit(system::prepare)).result();
            count.set(write);
            assertThatThrownBy(() -> get(runtime.submit(tx -> system.accept(tx, fixture))))
                    .hasCauseInstanceOf(SqliteFailure.class);
            get(runtime.submit(tx -> {
                system.check(fixture, false);
                assertThat(db.currentWrite().query("""
                        SELECT count(*) FROM m1_fund_hold WHERE trade=?
                        """, row -> row.getInt(1), fixture.offer().toString())).containsExactly(0);
                assertThat(db.currentWrite().query("""
                        SELECT count(*) FROM m1_settlement WHERE offer=?
                        """, row -> row.getInt(1), fixture.offer().toString())).containsExactly(0);
                assertThat(db.currentWrite().query("""
                        SELECT count(*) FROM m1_money_entry WHERE basis=?
                        """, row -> row.getInt(1), fixture.offer().toString())).containsExactly(0);
                return null;
            }));
            UUID settlement = get(runtime.submit(tx -> system.accept(tx, fixture))).result();
            assertThat(get(runtime.submit(tx -> system.accept(tx, fixture))).result()).isEqualTo(settlement);
            get(runtime.submit(tx -> { system.check(fixture, true); return null; }));
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void unknownCommitDuringRealSettlementNeverReturnsSuccessOrRunsAnotherCommand(boolean commitReachedStorage) throws Exception {
        Path path = dir.resolve("unknown-trade.sqlite");
        var armed = new AtomicBoolean();
        var laterWork = new AtomicBoolean();
        Fixture fixture;
        try (var db = SqliteDatabase.open(path, SqliteSchema.current(), file -> SqliteDatabaseTest.faulting(
                SqliteConnections.open(file, false, false), armed, "COMMIT", commitReachedStorage, false))) {
            var runtime = runtime(db);
            var services = new Services(db);
            fixture = get(runtime.submit(services::prepare)).result();
            Fixture prepared = fixture;
            assertThatThrownBy(() -> get(runtime.submit(tx -> {
                var id = services.accept(tx, prepared);
                armed.set(true);
                return id;
            }))).hasCauseInstanceOf(SqliteFailure.class).satisfies(failure ->
                    assertThat(((SqliteFailure) failure.getCause()).kind()).isEqualTo(SqliteFailure.Kind.UNKNOWN_COMMIT));
            assertThatThrownBy(() -> get(runtime.submit(tx -> laterWork.getAndSet(true))))
                    .isInstanceOf(java.util.concurrent.ExecutionException.class);
            assertThat(laterWork).isFalse();
            assertThatThrownBy(runtime::close).hasMessageContaining("did not stop cleanly");
        }
        assertThat(SqliteDatabase.quarantineMarker(path)).isRegularFile();
        assertThatThrownBy(() -> SqliteDatabase.open(path)).isInstanceOfSatisfying(SqliteFailure.class,
                failure -> assertThat(failure.kind()).isEqualTo(SqliteFailure.Kind.UNSAFE_CONNECTION));
        try (var reader = SqliteConnections.open(path, true, false)) {
            var scope = new SqliteUnitOfWork(reader, true);
            assertThat(scope.query("SELECT status FROM m1_trade_offer WHERE id=?", row -> row.getString(1),
                    fixture.offer().toString())).containsExactly(commitReachedStorage ? "SETTLED" : "OPEN");
            assertThat(scope.query("SELECT count(*) FROM m1_settlement WHERE offer=?", row -> row.getInt(1),
                    fixture.offer().toString())).containsExactly(commitReachedStorage ? 1 : 0);
            assertThat(scope.query("SELECT count(*) FROM ve_time_intent", row -> row.getInt(1)))
                    .containsExactly(commitReachedStorage ? 1 : 0);
        }
    }

    @Test
    void insufficientFundsKeepTheOfferOpenAndRequestIdentityCannotChangeItsTerms() throws Exception {
        try (var db = SqliteDatabase.open(dir.resolve("request.sqlite")); var runtime = runtime(db)) {
            var system = new Services(db);
            Fixture f = get(runtime.submit(system::prepare)).result();
            UUID request = id();
            var expensive = get(runtime.submit(tx -> system.settlement.offer(tx, f.sellerPlayer(), f.stock().owner(),
                    f.buyer(), f.stock().good(), 2, new Money(50_001), request))).result();
            assertThatThrownBy(() -> get(runtime.submit(tx -> system.settlement.offer(tx, f.sellerPlayer(),
                    f.stock().owner(), f.buyer(), f.stock().good(), 3, new Money(50_001), request))))
                    .hasCauseInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> get(runtime.submit(tx -> system.settlement.accept(tx, f.buyerPlayer(), f.buyer(),
                    expensive.id(), id())))).hasCauseInstanceOf(IllegalArgumentException.class);
            get(runtime.submit(tx -> {
                assertThat(system.trades.find(expensive.id()).orElseThrow().status()).isEqualTo(Settlement.Status.OPEN);
                assertThat(system.inventory.position(f.stock()).reserved()).isEqualTo(12);
                assertThat(system.funds.account(f.buyer()).total()).isEqualTo(50_000);
                return null;
            }));
            UUID decline = id();
            assertThat(get(runtime.submit(tx -> system.settlement.close(tx, f.buyerPlayer(), f.buyer(),
                    expensive.id(), true, decline))).result().status()).isEqualTo(Settlement.Status.DECLINED);
            get(runtime.submit(tx -> system.settlement.close(tx, f.buyerPlayer(), f.buyer(), expensive.id(), true, decline)));
            UUID settled = get(runtime.submit(tx -> system.accept(tx, f))).result();
            assertThat(get(runtime.submit(tx -> system.settlement.accept(tx, f.buyerPlayer(), f.buyer(), f.offer(), id()))).result())
                    .isEqualTo(settled);
            get(runtime.submit(tx -> { system.check(f, true); return null; }));
        }
    }

    @Test
    void rejectsWrongParticipantAndClosesAnOfferExactlyOnce() throws Exception {
        try (var db = SqliteDatabase.open(dir.resolve("cancel.sqlite")); var runtime = runtime(db)) {
            var system = new Services(db);
            Fixture f = get(runtime.submit(system::prepare)).result();
            assertThatThrownBy(() -> get(runtime.submit(tx -> system.settlement.accept(tx, id(), f.buyer(), f.offer(), id()))))
                    .hasCauseInstanceOf(IllegalArgumentException.class);
            var cancel = runtime.submit(tx -> system.settlement.close(tx, f.sellerPlayer(), f.stock().owner(), f.offer(), false, id()));
            var late = runtime.submit(tx -> system.accept(tx, f));
            assertThat(get(cancel).result().status()).isEqualTo(Settlement.Status.CANCELLED);
            assertThatThrownBy(() -> get(late)).hasCauseInstanceOf(IllegalArgumentException.class);
            assertThat(get(runtime.submit(tx -> system.inventory.position(f.stock()))).result().available()).isEqualTo(20);
        }
    }

    @Test
    void revokingTheOriginalSellerAuthorityPreventsSettlementAndAllowsSafeRecovery() throws Exception {
        try (var db = SqliteDatabase.open(dir.resolve("revocation.sqlite")); var runtime = runtime(db)) {
            var system = new Services(db);
            var f = get(runtime.submit(system::prepare)).result();
            var seller = get(runtime.submit(tx -> system.actors.register(tx, SystemUse.REGISTRATION,
                    Kind.ENTERPRISE, "enterprise", "fixture", id()))).result();
            UUID sellerAgent = id();
            UUID grant = get(runtime.submit(tx -> {
                system.actors.grant(tx, SystemUse.AUTHORITY_ADMINISTRATION, seller.id(),sellerAgent,
                        Permission.ACCOUNT_OPEN,"fixture",id());
                system.funds.open(tx,sellerAgent,seller.id(),id());
                return system.actors.grant(tx,SystemUse.AUTHORITY_ADMINISTRATION,seller.id(),sellerAgent,
                        Permission.TRADE_OFFER,"fixture",id());
            })).result();
            var source = new Inventory.Key(seller.id(),f.stock().location(),f.stock().good());
            UUID offer = get(runtime.submit(tx -> {
                system.invStore.change(tx,system.inventory.position(source),new Inventory.Position(source,3,0),"FIXTURE",id());
                return system.settlement.offer(tx,sellerAgent,seller.id(),f.buyer(),source.good(),3,new Money(200),id()).id();
            })).result();
            get(runtime.submit(tx -> { system.actors.revoke(tx,SystemUse.AUTHORITY_ADMINISTRATION,grant,"fixture",id()); return null; }));
            assertThatThrownBy(() -> get(runtime.submit(tx -> system.settlement.accept(tx,f.buyerPlayer(),f.buyer(),offer,id()))))
                    .hasCauseInstanceOf(IllegalArgumentException.class);
            get(runtime.submit(tx -> {
                assertThat(system.inventory.position(source).reserved()).isEqualTo(3);
                system.settlement.invalidate(tx,offer);
                assertThat(system.inventory.position(source).available()).isEqualTo(3);
                assertThat(system.funds.account(seller.id()).total()).isZero();
                assertThat(system.funds.account(f.buyer()).total()).isEqualTo(50_000);
                return null;
            }));
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void realProcessExitBeforeOrAfterCommitPreservesExactlyOneSettlement(boolean afterCommit) throws Exception {
        Path path=dir.resolve("child.sqlite"), log=dir.resolve("child.log");
        Fixture f;
        try (var db=SqliteDatabase.open(path); var runtime=runtime(db)) {
            f=get(runtime.submit(new Services(db)::prepare)).result();
        }
        var child=new ProcessBuilder(Path.of(System.getProperty("java.home"),"bin","java").toString(), "-cp",
                System.getProperty("ve.sqlite.testClasspath"), M1TradeCrashProbe.class.getName(), path.toString(),
                f.buyerPlayer().toString(), f.buyer().toString(), f.offer().toString(), f.request().toString(),
                Boolean.toString(afterCommit)).redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try {
            assertThat(child.waitFor(20,TimeUnit.SECONDS)).isTrue();
            assertThat(child.exitValue()).withFailMessage(Files.readString(log)).isEqualTo(49);
        } finally {
            if (child.isAlive()) child.destroyForcibly().waitFor(5, TimeUnit.SECONDS);
        }
        try (var db=SqliteDatabase.open(path); var runtime=runtime(db)) {
            var system=new Services(db);
            get(runtime.submit(tx -> { system.check(f,afterCommit); return null; }));
            UUID first=get(runtime.submit(tx -> system.accept(tx,f))).result();
            assertThat(get(runtime.submit(tx -> system.accept(tx,f))).result()).isEqualTo(first);
            get(runtime.submit(tx -> { system.check(f,true); return null; }));
        }
    }

    record Fixture(UUID sellerPlayer, UUID buyerPlayer, UUID buyer, Inventory.Key stock, UUID offer, UUID request) {}

    static final class Services {
        final ActorService actors;
        final Accounting funds;
        final Inventory inventory;
        final Settlement settlement;
        final SqliteDatabase database;
        final GoodsCatalog goods = GoodsCatalog.load(key -> true);
        final SqliteInventory invStore;
        final SqliteSettlement trades;

        Services(SqliteDatabase database) {
            this.database=database;
            actors=new ActorService(new SqliteActors(database));
            funds=new Accounting(actors,new SqliteAccounting(database));
            invStore=new SqliteInventory(database);
            inventory=new Inventory(actors,goods,invStore);
            trades=new SqliteSettlement(database);
            settlement=new Settlement(actors,funds,inventory,goods,trades);
        }

        Fixture prepare(Execution tx) {
            new SqliteGoods(database).initialize(goods);
            UUID a=id(), b=id();
            var seller=actors.personal(tx,a,id());
            var buyer=actors.personal(tx,b,id());
            funds.open(tx,a,seller.id(),id());
            funds.open(tx,b,buyer.id(),id());
            funds.bootstrap(tx,new Accounting.Bootstrap("test-funding","treasury",50_000));
            var treasury=actors.register(tx,SystemUse.REGISTRATION, Kind.PUBLIC_INSTITUTION,"treasury","fixture",id());
            // Test-only allocation using real repository transactions; no production entry.
            UUID funding=id();
            funds.reserveTrade(tx,treasury.id(),funding,50_000);
            funds.consumeTrade(tx,treasury.id(),buyer.id(),funding,50_000);
            var depot=inventory.initialize(treasury.id());
            var key=new Inventory.Key(seller.id(),depot.id(),"ve:iron_ingot");
            invStore.change(tx,inventory.position(key),new Inventory.Position(key,20,0),"FIXTURE",id());
            var offer=settlement.offer(tx,a,seller.id(),buyer.id(),key.good(),10,new Money(20_000),id());
            return new Fixture(a,b,buyer.id(),key,offer.id(),id());
        }

        UUID accept(Execution tx, Fixture f) {
            return settlement.accept(tx,f.buyerPlayer(),f.buyer(),f.offer(),f.request());
        }

        void check(Fixture f, boolean committed) {
            assertThat(funds.account(f.buyer()).total()).isEqualTo(committed ? 30_000 : 50_000);
            assertThat(funds.account(f.stock().owner()).total()).isEqualTo(committed ? 20_000 : 0);
            assertThat(inventory.position(f.stock()).total()).isEqualTo(committed ? 10 : 20);
            assertThat(inventory.position(f.stock()).reserved()).isEqualTo(committed ? 0 : 10);
            assertThat(inventory.position(new Inventory.Key(f.buyer(),f.stock().location(),f.stock().good())).total())
                    .isEqualTo(committed ? 10 : 0);
            assertThat(funds.reconciled()).isTrue();
            assertThat(inventory.reconciled()).isTrue();
            assertThat(trades.find(f.offer()).orElseThrow().status()).isEqualTo(committed ? Settlement.Status.SETTLED : Settlement.Status.OPEN);
            assertThat(database.currentWrite().query("SELECT count(*) FROM ve_time_intent WHERE intent_key LIKE 'trade-settled/%'",
                    row -> row.getInt(1))).containsExactly(committed ? 1 : 0);
        }
    }

    static Connection faulting(Connection delegate, String sql, AtomicInteger count) {
        return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[]{Connection.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("prepareStatement") && ((String) args[0]).stripLeading().startsWith(sql)
                            && count.get() > 0 && count.decrementAndGet() == 0) {
                        throw new SQLException("injected settlement write failure");
                    }
                    try { return method.invoke(delegate,args); }
                    catch (InvocationTargetException failure) { throw failure.getCause(); }
                });
    }
}

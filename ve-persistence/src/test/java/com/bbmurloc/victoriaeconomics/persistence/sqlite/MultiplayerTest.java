package com.bbmurloc.victoriaeconomics.persistence.sqlite;

import com.bbmurloc.victoriaeconomics.prototype.*;
import com.bbmurloc.victoriaeconomics.prototype.HexBoard.*;
import com.bbmurloc.victoriaeconomics.prototype.Negotiations.*;
import com.bbmurloc.victoriaeconomics.prototype.Research.Method;
import com.bbmurloc.victoriaeconomics.persistence.sqlite.PrototypeTest.World;
import com.bbmurloc.victoriaeconomics.time.EconomicCalendar;
import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

import static com.bbmurloc.victoriaeconomics.prototype.Negotiations.Reply.*;
import static com.bbmurloc.victoriaeconomics.prototype.Prototype.Action.*;
import static com.bbmurloc.victoriaeconomics.prototype.Scenario.Sector.*;
import static org.assertj.core.api.Assertions.*;

class MultiplayerTest {
    final PrototypeTest fixture = new PrototypeTest();
    final UUID a=fixture.alice, b=fixture.bob, c=UUID.randomUUID();
    World w;

    @BeforeEach void open(@TempDir Path dir) throws Exception {
        fixture.dir=dir;
        fixture.integrated=true;
        w=fixture.new World();
        w.live();
        w.partner();
        appoint(b);
    }

    void appoint(UUID player) throws Exception {
        w.call(tx -> w.game.govern(tx,a,2,Governance.Motion.APPOINT,0,player,UUID.randomUUID()));
    }

    @AfterEach void close() { w.close(); }

    void restart() throws Exception {
        close();
        w=fixture.new World();
        w.reconcile();
    }

    long offer(long qty, long price) throws Exception {
        return Long.parseLong(w.call(tx -> w.game.talks(tx,a).offer(tx,a,1,2,qty,price,UUID.randomUUID())));
    }
    void reply(UUID who,long id,int version,Reply op,long price) throws Exception {
        w.call(tx -> w.game.talks(tx,who).reply(tx,who,id,version,op,op==COUNTER?60:0,price,UUID.randomUUID()));
    }
    Negotiations.View latest() throws Exception {
        return w.call(tx -> w.game.talks(tx,a).list(a,Long.MAX_VALUE).getFirst());
    }

    void produce() throws Exception {
        w.act(FARM,START,0);
        w.tick(40);
        w.act(FARM,STOP,0);
        w.tick(20);
        assertThat(w.firm(FARM).wheat()).isEqualTo(60);
    }

    void purchase() throws Exception {
        long id=offer(60,45);
        assertThat(latest().quote().total()).isEqualTo(2700);
        reply(b,id,1,COUNTER,40);
        assertThat(latest().quote().total()).isEqualTo(2400);
        reply(a,id,2,COUNTER,42);
        assertThatThrownBy(() -> reply(b,id,1,ACCEPT,0)).hasCauseInstanceOf(IllegalArgumentException.class);
        reply(b,id,3,ACCEPT,0);
        reply(b,id,3,SIGN,0);
        assertThat(w.firm(BAKERY).cash().reserved()).isZero();
        assertThat(w.firm(FARM).wheat()).isEqualTo(60);
        restart();
        UUID request=UUID.randomUUID();
        assertThatThrownBy(() -> w.call(tx -> {
            w.game.talks(tx,a).reply(tx,a,id,3,SIGN,0,0,request);
            throw new IllegalStateException("Injected after settlement");
        })).hasCauseInstanceOf(IllegalStateException.class);
        assertThat(w.firm(FARM).wheat()).isEqualTo(60);
        assertThat(latest().quote().settlement()).isNull();
        w.reconcile();
        var first=w.clock.submit(tx -> w.game.talks(tx,a).reply(tx,a,id,3,SIGN,0,0,request));
        var duplicate=w.clock.submit(tx -> w.game.talks(tx,a).reply(tx,a,id,3,SIGN,0,0,request));
        assertThat(first.get().result()).isEqualTo(duplicate.get().result());
        assertThatThrownBy(() -> reply(a,id,3,SIGN,0)).hasCauseInstanceOf(IllegalArgumentException.class);
        assertThat(latest().quote().settlement()).isNotNull();
        assertThat(latest().quote().state()).isEqualTo(State.FILLED);
        var farm=w.firm(FARM);
        assertThat(farm.wheat()).isZero();
        assertThat(farm.firm().costs().cogs()).isEqualTo(1800);
        assertThat(farm.cash().total()).isEqualTo(20720);
        assertThat(farm.firm().costs().profit()).isEqualTo(720);
        assertThat(farm.firm().plan().quote()).isEqualTo(40);
        var bakery=w.firm(BAKERY);
        assertThat(bakery.cash().total()).isEqualTo(17480);
        assertThat(bakery.wheat()).isEqualTo(60);
        assertThat(bakery.firm().costs().materials()).isEqualTo(2520);
        assertThat(bakery.firm().costs().purchases()).isEqualTo(2520);
        assertThat(w.call(tx -> w.game.history(0,Scenario.WHEAT,1).getFirst()).price()).isEqualTo(42);
        w.reconcile();
    }

    @Test void versionedTradeRollsBackAndReplaysExactlyOnce() throws Exception {
        produce();
        purchase();
        UUID receipt=latest().quote().settlement();
        restart();
        assertThat(latest().quote().settlement()).isEqualTo(receipt);
    }

    @Test void rejectionPrivacyAndResourceCompetition() throws Exception {
        long id=offer(60,42);
        assertThat(latest().check().stock()).isFalse();
        var hidden=w.call(tx -> w.game.talks(tx,c).list(c,Long.MAX_VALUE));
        assertThat(hidden).isEmpty();
        for (UUID who : List.of(a,c))
            assertThatThrownBy(() -> reply(who,id,1,ACCEPT,0)).hasCauseInstanceOf(IllegalArgumentException.class);
        reply(b,id,1,END,0);
        assertThat(latest().quote().state()).isEqualTo(State.CLOSED);
        assertThatThrownBy(() -> reply(b,id,1,COUNTER,42)).hasCauseInstanceOf(IllegalArgumentException.class);
        for (long invalid : List.of(-1L,0L,Long.MAX_VALUE)) {
            assertThatThrownBy(() -> offer(invalid,100)).hasCauseInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> offer(1,invalid)).hasCauseInstanceOf(IllegalArgumentException.class);
        }
        int remote=w.call(tx -> w.game.found(tx,b,"West",BAKERY,5,1,UUID.randomUUID()));
        int machine=w.call(tx -> w.game.found(tx,b,"Mach",WORKS,5,0,UUID.randomUUID()));
        for (int firm : List.of(91,92,remote,machine,1))
            assertThatThrownBy(() -> w.call(tx -> w.game.talks(tx,a).offer(tx,a,1,firm,2,1,UUID.randomUUID())))
                    .hasCauseInstanceOf(IllegalArgumentException.class);
        produce();
        long second=offer(60,42);
        reply(b,second,1,ACCEPT,0);
        reply(a,second,1,SIGN,0);
        w.call(tx -> w.game.configure(tx,b,2,ProductionPolicy.Setting.FLOOR,19999,UUID.randomUUID()));
        assertThat(latest().check().funds()).isFalse();
        assertThatThrownBy(() -> reply(b,second,1,SIGN,0)).hasCauseInstanceOf(IllegalArgumentException.class);
        w.call(tx -> w.game.configure(tx,b,2,ProductionPolicy.Setting.FLOOR,0,UUID.randomUUID()));
        w.call(tx -> w.game.order(tx,b,2,1,1,40,UUID.randomUUID()));
        assertThatThrownBy(() -> reply(b,second,1,SIGN,0)).hasCauseInstanceOf(IllegalArgumentException.class);
        assertThat(w.firm(FARM).wheat()).isEqualTo(59);
        appoint(c);
        appoint(b);
        assertThat(latest().check().authority()).isFalse();
        assertThatThrownBy(() -> reply(b,second,1,SIGN,0)).hasCauseInstanceOf(IllegalArgumentException.class);
        w.reconcile();
    }

    Research.View view(UUID player) throws Exception { return w.call(tx -> w.game.research(tx,player).view(player)); }
    void bid(UUID who,int lot,long amount) throws Exception {
        var sale=view(who).auction();
        w.call(tx -> w.game.bid(tx,who,sale.sale(),sale.round(),lot,amount,UUID.randomUUID()));
    }
    long held(UUID player) throws Exception { return w.call(tx -> w.game.walletHeld(tx,player)); }
    int count(UUID player) throws Exception { return view(player).arrows().values().stream().mapToInt(i->i).sum(); }

    @Test void sealedRevisionsSecondPriceAndRestart() throws Exception {
        var map=view(a).map();
        for (int i=0;i<3;i++) {
            bid(a,0,500+200*i);
            bid(b,0,i==0?600:800);
            bid(c,0,i==0?400:i==1?600:700);
            assertThat(held(a)).isEqualTo(500+200*i);
            assertThat(view(a).auction().publicBids()).hasSize(i*3);
            assertThat(count(a)).isZero();
            var current=view(a);
            restart();
            assertThat(view(a)).isEqualTo(current);
            assertThat(view(b).map()).isEqualTo(map);
            w.tick(20);
        }
        assertThat(count(a)).isEqualTo(3);
        assertThat(w.status().wallet()).isEqualTo(59200);
        assertThat(count(b)+count(c)).isZero();
        for (var player : List.of(a,b,c)) assertThat(held(player)).isZero();
        restart();
        assertThat(count(a)).isEqualTo(3);
        assertThat(view(b).auction().publicBids()).hasSize(9);
    }

    @Test void tiesTwoPacksWithdrawalAndPersonalCapital() throws Exception {
        bid(a,0,59000);
        bid(a,1,1000);
        assertThatThrownBy(() -> bid(a,1,1001)).hasCauseInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> bid(a,0,99)).hasCauseInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> w.call(tx -> w.game.found(tx,a,"Test",FARM,1,0,UUID.randomUUID())))
                .hasCauseInstanceOf(IllegalArgumentException.class);
        assertThat(held(a)).isEqualTo(60000);
        bid(a,0,0);
        bid(a,1,500);
        bid(b,1,500);
        bid(b,0,1700);
        w.tick(60);
        assertThat(count(a)).isEqualTo(3);
        assertThat(count(b)).isEqualTo(3);
        assertThat(w.status().wallet()).isEqualTo(59500);
        assertThat(w.call(tx -> w.game.market(tx,b)).wallet()).isEqualTo(99900);
        w.tick(120);
        assertThat(count(a)+count(b)).isEqualTo(6);
    }

    void buyBags(UUID player,int bags) throws Exception {
        for (int i=0;i<bags;i++) {
            var packs=new ArrayList<Arrow>();
            for (int j=0;j<3;j++) {
                var lot=view(player).auction().packs();
                assertThat(lot).hasSize(6);
                packs.addAll(lot);
                bid(player,0,100);
                bid(player,1,100);
                w.tick(60);
            }
            for (Arrow arrow : Arrow.values()) assertThat(Collections.frequency(packs,arrow)).isEqualTo(3);
        }
    }

    String place(UUID player,Cell from,int d) throws Exception {
        var board=view(player).map();
        Arrow arrow=from.equals(HexBoard.CENTER)?Arrow.B2:Arrow.values()[board.tiles().get(from).ordinal()*2];
        UUID request=UUID.randomUUID();
        return w.call(tx -> w.game.research(tx,player).place(tx,player,board.version(),from,arrow,d,request));
    }

    Method discover(UUID player,Cell goal) throws Exception {
        int n=goal.distance();
        int d=HexBoard.DIRECTIONS.indexOf(new Cell(goal.q()/n,goal.r()/n));
        place(player,HexBoard.CENTER,d);
        for (int i=2;i<n-1;i++) place(player,HexBoard.CENTER.step(d,i),d);
        return Method.valueOf(place(player,HexBoard.CENTER.step(d,n-1),d));
    }

    void recipe(UUID player,int firm,Method method,boolean assign) throws Exception {
        w.call(tx -> w.game.research(tx,player).recipe(tx,player,firm,method,assign,UUID.randomUUID()));
    }

    List<Cell> goals(UUID player) throws Exception {
        var map=view(player).map();
        return map.tiles().keySet().stream().filter(x -> map.tiles().get(x)==Tile.GOAL).toList();
    }

    @Test void discoveryWithdrawalAndAdminRecoveryKeepRights() throws Exception {
        buyBags(b,1);
        var method=discover(b,goals(b).getFirst());
        var discovery=view(b).discoveries().getFirst();
        var map=view(b).map();
        int stock=count(b);
        long first=discovery.path().getFirst(), last=discovery.path().getLast();
        assertThatThrownBy(() -> w.call(tx -> w.game.research(tx,b).remove(tx,b,map.version(),first,true,UUID.randomUUID())))
                .hasCauseInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> w.call(tx -> w.game.research(tx,b).remove(tx,b,map.version(),last,false,UUID.randomUUID())))
                .hasCauseInstanceOf(IllegalArgumentException.class);
        w.call(tx -> w.game.research(tx,b).remove(tx,b,map.version(),last,true,UUID.randomUUID()));
        assertThat(count(b)).isEqualTo(stock);
        var edge=map.edges().getLast();
        assertThatThrownBy(() -> place(b,edge.from(),edge.direction())).hasCauseInstanceOf(IllegalArgumentException.class);
        recipe(b,2,method,true);
        bid(a,0,300);
        long version=view(a).map().version();
        assertThatThrownBy(() -> w.call(tx -> w.game.research(tx,b).rebuild(tx,b,false,version)))
                .hasCauseInstanceOf(IllegalArgumentException.class);
        w.call(tx -> w.game.research(tx,a).rebuild(tx,a,true,version));
        restart();
        assertThat(held(a)).isZero();
        assertThat(goals(a)).hasSize(2);
        assertThat(view(b).map().edges()).isEmpty();
        assertThat(view(b).discoveries().getFirst().expires()).isEqualTo(discovery.expires());
        assertThat(count(b)).isEqualTo(stock);
        recipe(b,2,method,false);
        assertThatThrownBy(() -> recipe(b,2,method,true)).hasCauseInstanceOf(IllegalArgumentException.class);
        w.tick(20);
        assertThat(view(a).auction().round()).isEqualTo(1);
    }

    @Test void staleSignaturesAndFilledWarehouse() throws Exception {
        long id=offer(60,40);
        reply(b,id,1,ACCEPT,0);
        produce();
        reply(a,id,1,SIGN,0);
        reply(b,id,1,COUNTER,41);
        assertThat(latest().quote().sold()).isFalse();
        assertThat(latest().quote().state()).isEqualTo(State.OFFERED);
        assertThatThrownBy(() -> reply(b,id,1,SIGN,0)).hasCauseInstanceOf(IllegalArgumentException.class);
        w.act(FARM,START,0);
        w.tick(180);
        w.act(FARM,STOP,0);
        w.tick(20);
        w.call(tx -> w.game.order(tx,b,2,1,260,40,UUID.randomUUID()));
        assertThat(latest().check().space()).isFalse();
        assertThat(w.firm(BAKERY).wheat()).isEqualTo(260);
        reply(a,id,2,ACCEPT,0);
        assertThatThrownBy(() -> reply(b,id,2,SIGN,0)).hasCauseInstanceOf(IllegalArgumentException.class);
        w.reconcile();
    }

    @Test void twoPlayersRaceForOneEndpointAndReplay() throws Exception {
        buyBags(a,1);
        buyBags(b,1);
        long version=view(a).map().version();
        UUID request=UUID.randomUUID();
        var first=w.clock.submit(tx -> w.game.research(tx,a).place(tx,a,version,HexBoard.CENTER,Arrow.R1,0,request));
        var second=w.clock.submit(tx -> w.game.research(tx,b).place(tx,b,version,HexBoard.CENTER,Arrow.G1,0,UUID.randomUUID()));
        first.get();
        assertThatThrownBy(second::get).hasCauseInstanceOf(IllegalArgumentException.class);
        restart();
        w.call(tx -> w.game.research(tx,a).place(tx,a,version,HexBoard.CENTER,Arrow.R1,0,request));
        assertThat(count(a)).isEqualTo(17);
        assertThat(count(b)).isEqualTo(18);
        long now=view(b).map().version();
        assertThatThrownBy(() -> w.call(tx -> w.game.research(tx,b).place(tx,b,now,HexBoard.CENTER,Arrow.G1,0,UUID.randomUUID())))
                .hasCauseInstanceOf(IllegalArgumentException.class);
        assertThat(view(b).map().edges()).hasSize(1);
    }

    @Test void auctionBoundaryFailureReplaysOnce() throws Exception {
        bid(a,0,800);
        bid(b,0,600);
        w.tick(40);
        w.interruptAfter=60;
        w.clock.advance(new com.bbmurloc.victoriaeconomics.time.EconomicDuration(20)).get();
        assertThatThrownBy(() -> w.clock.termination().get(10,java.util.concurrent.TimeUnit.SECONDS))
                .hasRootCauseMessage("Injected before commit");
        assertThatThrownBy(w::close).hasRootCauseMessage("Injected before commit");
        w=fixture.new World();
        assertThat(w.status().wallet()).isEqualTo(59400);
        assertThat(held(a)+held(b)).isZero();
        assertThat(count(a)).isEqualTo(3);
        assertThat(view(a).auction().round()).isEqualTo(1);
        restart();
        assertThat(count(a)).isEqualTo(3);
        assertThat(w.status().wallet()).isEqualTo(59400);
    }

    @Test void failedBidReplacementRestoresHoldAndRound() throws Exception {
        bid(a,0,400);
        var sale=view(a).auction();
        assertThatThrownBy(() -> w.call(tx -> {
            w.game.bid(tx,a,sale.sale(),1,0,800,UUID.randomUUID());
            throw new IllegalStateException("Injected after hold replacement");
        })).hasCauseInstanceOf(IllegalStateException.class);
        restart();
        assertThat(held(a)).isEqualTo(400);
        assertThat(view(a).auction()).isEqualTo(sale);
        w.tick(20);
        assertThatThrownBy(() -> w.call(tx -> w.game.bid(tx,a,sale.sale(),1,0,100,UUID.randomUUID())))
                .hasCauseInstanceOf(IllegalArgumentException.class);
        w.tick(40);
        assertThat(held(a)).isZero();
        assertThat(w.status().wallet()).isEqualTo(59900);
        assertThat(count(a)).isEqualTo(3);
    }

    @Test void threeDaysFromNegotiatedWheatToRealBreadAndOpenAccess() throws Exception {
        produce();
        long lost=offer(60,45);
        reply(b,lost,1,COUNTER,40);
        reply(a,lost,2,END,0);
        long competition=offer(60,40);
        reply(b,competition,1,ACCEPT,0);
        reply(a,competition,1,SIGN,0);
        purchase();
        assertThatThrownBy(() -> reply(b,competition,1,SIGN,0)).hasCauseInstanceOf(IllegalArgumentException.class);
        w.tick(120); // The first sale elapsed while growing wheat. Start at the next full bag.
        buyBags(b,2);
        bid(a,0,800);
        var methods=new ArrayList<Method>();
        for (Cell goal : goals(b)) methods.add(discover(b,goal));
        assertThat(methods).containsExactlyInAnyOrder(Method.GRAIN,Method.LABOR,Method.YIELD);
        assertThat(view(a).complete()).isTrue();
        assertThat(held(a)).isZero();
        int other=w.call(tx -> w.game.found(tx,a,"Other",BAKERY,10,0,UUID.randomUUID()));
        for (var method : methods) {
            assertThatThrownBy(() -> recipe(a,other,method,false)).hasCauseInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> recipe(b,other,method,true)).hasCauseInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> recipe(b,92,method,true)).hasCauseInstanceOf(IllegalArgumentException.class);
            recipe(b,2,method,true);
        }
        w.call(tx -> w.game.act(tx,b,2,PRICE,170,UUID.randomUUID()));
        recipe(b,2,Method.GRAIN,false);
        w.call(tx -> w.game.act(tx,b,2,START,0,UUID.randomUUID()));
        w.tick(20);
        var grain=w.firm(BAKERY).batch();
        assertThat(grain.inputCost()).isEqualTo(24*42);
        assertThat(grain.workers()).isEqualTo(40);
        recipe(b,2,Method.YIELD,false);
        w.tick(20);
        assertThat(w.firm(BAKERY).firm().costs().wages()).isEqualTo(grain.payroll());
        var yieldBatch=w.firm(BAKERY).batch();
        assertThat(yieldBatch.input()).isEqualTo(36);
        assertThat(yieldBatch.output()).isEqualTo(12);
        assertThat(yieldBatch.inputCost()).isEqualTo(36*42);
        w.call(tx -> w.game.act(tx,b,2,STOP,0,UUID.randomUUID()));
        w.tick(20);
        var costs=w.firm(BAKERY).firm().costs();
        assertThat(costs.revenue()).isPositive();
        assertThat(costs.finished()+costs.cogs()).isEqualTo(2520+grain.payroll()+yieldBatch.payroll());
        assertThat(costs.materials()).isZero();
        System.out.println("After two batches: "+costs+" bread="+w.firm(BAKERY).bread());
        w.tick(3*EconomicCalendar.DEFAULT.dayLength()-120);
        w.act(FARM,START,0);
        w.tick(20);
        recipe(b,2,Method.LABOR,false);
        w.call(tx -> w.game.act(tx,b,2,START,0,UUID.randomUUID()));
        w.tick(20);
        var labor=w.firm(BAKERY).batch();
        assertThat(labor.workers()).isEqualTo(30);
        assertThat(labor.input()).isEqualTo(30);
        assertThat(labor.output()).isEqualTo(10);
        assertThat(labor.due()).isEqualTo(view(b).discoveries().getFirst().expires());
        assertThatThrownBy(() -> recipe(a,other,Method.LABOR,false)).hasCauseInstanceOf(IllegalArgumentException.class);
        recipe(b,2,Method.STANDARD,false);
        w.tick(20);
        recipe(a,other,Method.LABOR,false);
        assertThat(w.firm(BAKERY).firm().costs().wages()).isEqualTo(costs.wages()+labor.payroll());
        assertThat(view(a).auction().sale()).isZero();
        w.reconcile();
    }
}

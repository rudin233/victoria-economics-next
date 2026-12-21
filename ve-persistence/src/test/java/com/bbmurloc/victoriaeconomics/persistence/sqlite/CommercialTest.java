package com.bbmurloc.victoriaeconomics.persistence.sqlite;

import com.bbmurloc.victoriaeconomics.prototype.*;
import com.bbmurloc.victoriaeconomics.prototype.PrototypeRepository.*;
import com.bbmurloc.victoriaeconomics.prototype.OreTrade.*;
import java.util.*;
import java.nio.file.Path;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static com.bbmurloc.victoriaeconomics.prototype.Scenario.*;
import static com.bbmurloc.victoriaeconomics.prototype.Scenario.Sector.*;
import static com.bbmurloc.victoriaeconomics.prototype.Prototype.Action.*;
import static com.bbmurloc.victoriaeconomics.prototype.Prototype.Plant.*;
import static org.assertj.core.api.Assertions.*;

class CommercialTest {
    final PrototypeTest fixture=new PrototypeTest();
    final UUID a=fixture.alice,b=fixture.bob,c=id(),d=id();
    PrototypeTest.World w;
    static UUID id() { return UUID.randomUUID(); }
    @BeforeEach void init(@TempDir Path dir) throws Exception {
        fixture.dir=dir;
        fixture.integrated=fixture.commercial=true;
        w=fixture.new World();
        w.live();
        w.partner();
    }
    @AfterEach void close() { w.close(); }
    void restart() throws Exception {
        var sites=w.sites;
        close();
        w=fixture.new World();
        w.sites.addAll(sites);
        w.reconcile();
    }
    int found(UUID player,Sector type,int zone) throws Exception {
        return w.call(tx->w.game.found(tx,player,"C"+tx.sequence(),type,20,zone,id()));
    }
    void machine(UUID player,int f,Site site,int machine) throws Exception {
        w.sites.add(site);
        w.call(tx->w.game.equipment(tx,player,f,INSTALL,machine,site,id()));
    }
    void line(UUID player,int f,Sector sector) throws Exception {
        line(player,f,new Site(f,80,10,sector));
    }
    void line(UUID player,int f,Site location) throws Exception {
        String kit=w.call(tx->w.game.equipment(tx,player,f,KIT,0,null,id()));
        machine(player,f,location,Integer.parseInt(kit.substring(1)));
    }
    void run(UUID player,int f,boolean on) throws Exception {
        w.call(tx->w.game.act(tx,player,f,on?START:STOP,0,id()));
    }
    Hand hand(String good,int q) { return new Hand(good,1,q,true); }
    Deal sample(int mill,String good,int q) throws Exception {
        Hand hand=hand(good,q);
        String receipt=w.call(tx->w.game.ore(tx,a).offer(tx,hand,mill,q,40,id()));
        long deal=Long.parseLong(receipt);
        w.call(tx->w.game.ore(tx,b).reply(tx,deal,1,"counter",q,30,id()));
        assertThatThrownBy(()->w.call(tx->w.game.ore(tx,a).reply(tx,deal,1,"accept",0,0,id()))).hasCauseInstanceOf(IllegalArgumentException.class);
        w.call(tx->w.game.ore(tx,a).reply(tx,deal,2,"accept",0,0,id()));
        w.call(tx->w.game.ore(tx,b).reply(tx,deal,2,"sign",0,0,id()));
        UUID request=id();
        var proof=w.call(tx->w.game.ore(tx,a).prepare(tx,deal,2,hand,request)).orElseThrow();
        assertThat(w.call(tx->w.game.ore(tx,a).prepare(tx,deal,2,hand,request)).isEmpty()).isTrue();
        return proof;
    }
    void finish(Deal proof,Result result) throws Exception {
        w.call(tx->{ w.game.ore(tx,a).finish(tx,proof,result); return true; });
    }
    long available(int f,String good) throws Exception {
        return w.call(tx->w.game.available(w.game.report(tx,b,f).firm(),good));
    }
    int smelt() throws Exception {
        int mill=found(b,MILL,0);
        line(b,mill,MILL);
        var proof=sample(mill,ORE,20);
        finish(proof,Result.VERIFIED);
        finish(proof,Result.VERIFIED);
        finish(sample(mill,COAL,10),Result.VERIFIED);
        assertThat(w.status().wallet()).isEqualTo(60900);
        assertThat(available(mill,ORE)).isEqualTo(20);
        run(b,mill,true);
        w.tick(40);
        run(b,mill,false);
        w.tick(20);
        assertThat(available(mill,INGOT)).isEqualTo(18);
        var costs=w.call(tx->w.game.report(tx,b,mill)).firm().costs();
        assertThat(costs.finished()+costs.cogs()).isEqualTo(1650);
        assertThat(costs.materials()).isZero();
        System.out.println("VE20,mill,"+w.status().tick()+","+supply()+","+costs.wages()+","+costs.purchases()+","+costs.revenue()+","+costs.profit()+","+available(mill,INGOT));
        return mill;
    }

    @Test void samplesIntoExistingMill() throws Exception {
        smelt();
        for(var type:List.of(MINE,PIT)) {
            int f=found(c,type,0);
            assertThatThrownBy(()->run(c,f,true)).hasCauseInstanceOf(IllegalArgumentException.class);
        }
        restart();
        assertThat(w.status().wallet()).isEqualTo(60900);
    }
    @Test void handChangedOrEvidenceLost() throws Exception {
        int mill=found(b,MILL,0);
        assertThatThrownBy(()->w.call(tx->w.game.ore(tx,a).offer(tx,hand(ORE,2),mill,3,20,id())))
                .hasCauseInstanceOf(IllegalArgumentException.class);
        var op=sample(mill,ORE,10);
        finish(op,Result.UNCHANGED);
        assertThat(w.call(tx->w.game.report(tx,b,mill)).cash().reserved()).isZero();
        var next=sample(mill,ORE,10);
        finish(next,Result.UNKNOWN);
        restart();
        finish(next,Result.VERIFIED);
        assertThat(available(mill,ORE)).isZero();
        assertThat(w.call(tx->w.game.report(tx,b,mill)).cash().reserved()).isEqualTo(300);
        w.reconcile();
    }
    @Test void boundedGenerationAndWaves() {
        for(int layout=0;layout<3;layout++) {
            var cells=Cavern.plan(42,layout).cells();
            assertThat(cells).isEqualTo(Cavern.plan(42,layout).cells()).containsValue(Cavern.Floor.IRON).containsValue(Cavern.Floor.COAL);
            var queue=new ArrayDeque<Cavern.Point>();
            var seen=new HashSet<Cavern.Point>();
            queue.add(new Cavern.Point(0,0));
            while(!queue.isEmpty()) {
                var p=queue.remove();
                if(!cells.containsKey(p)||!seen.add(p)) continue;
                int x=p.x(),z=p.z();
                for(int i:List.of(-1,1)) {
                    queue.add(new Cavern.Point(x+i,z));
                    queue.add(new Cavern.Point(x,z+i));
                }
            }
            assertThat(seen).hasSize(cells.size());
        }
        assertThat(Cavern.canRotate(1,1,true,Set.of(a),0)).isFalse();
        assertThat(Cavern.canRotate(1,1,true,Set.of(),1)).isFalse();
        assertThat(Cavern.canRotate(1,1,true,Set.of(),0)).isTrue();
        assertThat(Cavern.canRotate(2,1,true,Set.of(),0)).isFalse();
        assertThat(Cavern.wave(0,0)).isZero();
        assertThat(Cavern.wave(10,11)).isOne();
    }

    long project(int buyer,int raw,int machines,long budget) throws Exception {
        return Long.parseLong(w.call(tx->w.game.projects(tx,d).create(tx,buyer,raw,machines,budget,id())));
    }
    Projects.View view(long id) throws Exception {
        return w.call(tx->w.game.projects(tx,a).list().stream().filter(v->v.project().id()==id).findFirst().orElseThrow());
    }
    void pack(UUID player,long id,String op,int f,int qty,long price) throws Exception {
        long version=view(id).project().version();
        w.call(tx->w.game.projects(tx,player).act(tx,id,version,op,f,qty,price,id()));
    }
    int expansion() throws Exception {
        int mill=smelt(),works=found(c,WORKS,0),bakery=found(d,BAKERY,0);
        line(c,works,WORKS);
        w.call(tx->w.game.order(tx,c,works,mill,10,130,id()));
        run(c,works,true);
        run(a,1,true);
        w.tick(40);
        run(c,works,false);
        run(a,1,false);
        long project=project(bakery,30,1,4000);
        pack(c,project,"pack",works,1,2500);
        pack(a,project,"pack",1,30,1200);
        for(int f:List.of(1,works)) pack(d,project,"select",f,0,0);
        assertThat(view(project).cost()).isEqualTo(3700);
        pack(d,project,"approve",0,0,0);
        pack(a,project,"pledge",1,0,0);
        pack(c,project,"pack",works,1,3000);
        assertThat(view(project).project().signed()).isFalse();
        pack(d,project,"select",works,0,0);
        assertThat(view(project).condition()).isEqualTo("overBudget");
        pack(c,project,"pack",works,1,2500);
        pack(d,project,"select",works,0,0);
        pack(d,project,"approve",0,0,0);
        pack(a,project,"pledge",1,0,0);
        restart();
        long version=view(project).project().version();
        assertThatThrownBy(()->w.call(tx->{
            w.game.projects(tx,c).act(tx,project,version,"pledge",works,0,0,id());
            throw new IllegalStateException("interrupt");
        })).hasCauseInstanceOf(IllegalStateException.class);
        assertThat(available(bakery,WHEAT)).isZero();
        assertThat(available(works,TOOL)).isOne();
        pack(c,project,"pledge",works,0,0);
        assertThat(view(project).project().state()).isEqualTo("FILLED");
        assertThat(view(project).packs()).allMatch(x->x.settlement()!=null);
        assertThat(available(bakery,WHEAT)).isEqualTo(30);
        assertThatThrownBy(()->pack(c,project,"pledge",works,0,0)).hasCauseInstanceOf(IllegalArgumentException.class);
        w.reconcile();
        var costs=w.call(tx->w.game.report(tx,d,bakery)).firm().costs();
        System.out.println("VE20,project,"+w.status().tick()+","+supply()+","+costs.wages()+","+costs.purchases()+","+costs.revenue()+","+costs.profit()+","+available(bakery,WHEAT));
        return bakery;
    }
    @Test void exactCoverInstallsOnlyPaidMachine() throws Exception {
        int bakery=expansion();
        machine(d,bakery,new Site(7,80,11,BAKERY),3);
        run(d,bakery,true);
        w.tick(40);
        assertThat(w.call(tx->w.game.operations(bakery,-1)).made()).isEqualTo(10);
    }

    @Test void competingBuyersSplitCapacityAndRecover() throws Exception {
        int farm=found(b,FARM,1),first=found(c,BAKERY,2),second=found(d,BAKERY,2);
        lineWest(farm);
        w.tick(7);
        long cash=w.call(tx->w.game.report(tx,d,second)).cash().total();
        w.call(tx->w.game.order(tx,c,first,farm,50,43,false,id()));
        assertThatThrownBy(()->w.call(tx->w.game.order(tx,d,second,farm,40,46,false,id())))
                .hasCauseInstanceOf(IllegalArgumentException.class);
        assertThat(w.call(tx->w.game.report(tx,d,second)).cash().total()).isEqualTo(cash);
        UUID request=id();
        for(int i=0;i<2;i++) w.call(tx->w.game.order(tx,d,second,farm,10,43,false,request));
        w.call(tx->w.game.order(tx,d,second,farm,30,46,true,id()));
        assertThat(w.call(tx->w.game.report(tx,d,second)).cash().total()).isEqualTo(cash-1810);
        var routes=w.call(tx->w.game.network());
        assertThat(routes).extracting(Freight.Edge::used).containsExactly(30L,30L,60L);
        System.out.println("VE20,freight,"+w.status().tick()+","+supply()+",0,1810,0,0,"+available(second,WHEAT));
        restart();
        w.tick(19);
        assertThat(available(second,WHEAT)).isZero();
        w.tick(1);
        assertThat(available(second,WHEAT)).isEqualTo(10);
        w.tick(20);
        assertThat(available(second,WHEAT)).isEqualTo(40);
        var released=w.call(tx->w.game.network());
        assertThat(released).allMatch(e->e.used()==0);
    }

    void lineWest(int farm) throws Exception {
        w.call(tx->w.game.equipment(tx,b,farm,KIT,0,null,id()));
        machine(b,farm,new Site(-200,80,0,FARM),1);
        run(b,farm,true);
        w.tick(100);
        run(b,farm,false);
        w.tick(20);
    }

    @Test void automaticSupplyAlsoUsesSharedLines() throws Exception {
        int farm=found(b,FARM,1),bakery=found(c,BAKERY,2),rival=found(d,BAKERY,2);
        lineWest(farm);
        w.call(tx->w.game.equipment(tx,c,bakery,KIT,0,null,id()));
        machine(c,bakery,new Site(200,80,0,BAKERY),2);
        w.call(tx->w.game.act(tx,b,farm,PRICE,20,id()));
        w.call(tx->w.game.order(tx,d,rival,farm,60,50,false,id()));
        w.call(tx->w.game.configure(tx,c,bakery,ProductionPolicy.Setting.IMPORT,0,id()));
        run(c,bakery,true);
        w.tick(20);
        var loads=w.call(tx->w.game.network());
        assertThat(loads.get(2).used()).isEqualTo(30);
        assertThat(available(bakery,WHEAT)).isZero();
        w.tick(20);
        assertThat(w.call(tx->w.game.report(tx,c,bakery)).batch()).isNotNull();
    }

    long plan(UUID player,int f,long version,int supply,int need) throws Exception {
        return Long.parseLong(w.call(tx->w.game.industry(tx,player).publish(tx,f,version,supply,need,false,id())));
    }
    Industry.Board board(UUID player) throws Exception {
        return w.call(tx->w.game.industry(tx,player).board(0));
    }
    @Test void independentIntentionsAndRealOrder() throws Exception {
        int mill=smelt(),one=found(c,WORKS,0),two=found(d,WORKS,0);
        long x=plan(b,mill,0,40,0),y=plan(c,one,0,1,30);
        plan(d,two,0,1,20);
        assertThat(board(a).balance(INGOT)).isEqualTo(-10);
        int three=found(a,WORKS,0);
        plan(a,three,0,0,20);
        assertThat(board(d).balance(INGOT)).isEqualTo(-30);
        assertThatThrownBy(()->plan(a,mill,x,10,0)).isInstanceOf(Exception.class);
        assertThatThrownBy(()->plan(b,mill,0,10,0)).hasCauseInstanceOf(IllegalArgumentException.class);
        long version=Long.parseLong(w.call(tx->w.game.industry(tx,b).link(tx,mill,one,x,y,0,"invite",id())));
        assertThat(board(d).links()).isEmpty();
        restart();
        w.call(tx->w.game.industry(tx,c).link(tx,one,mill,y,x,version,"cooperate",id()));
        assertThat(board(b).links()).isEqualTo(board(c).links()).hasSize(1);
        assertThat(available(mill,INGOT)).isEqualTo(18);
        assertThat(available(one,INGOT)).isZero();
        long quote=Long.parseLong(w.call(tx->w.game.talks(tx,b).offer(tx,b,mill,one,10,130,id())));
        for(UUID actor:List.of(c,c,b)) {
            var op=actor==c && w.call(tx->w.game.talks(tx,c).list(c,Long.MAX_VALUE).getFirst().quote().state())
                    ==Negotiations.State.OFFERED?Negotiations.Reply.ACCEPT:Negotiations.Reply.SIGN;
            w.call(tx->w.game.talks(tx,actor).reply(tx,actor,quote,1,op,0,0,id()));
        }
        assertThat(available(one,INGOT)).isEqualTo(10);
        plan(c,one,y,0,0);
        assertThat(board(b).balance(INGOT)).isZero();
        assertThat(board(b).links()).isEmpty();
        w.reconcile();
    }

    City.MapView city(UUID person) throws Exception {
        return w.call(tx->w.game.city(tx,person).view());
    }
    void land(UUID person,String op,int cell,int end,int firm,UUID target,long price) throws Exception {
        long version=city(person).revision();
        UUID request=id();
        for(int i=0;i<2;i++)
            w.call(tx->w.game.city(tx,person).act(tx,op,version,cell,end,firm,target,price,request));
    }
    void lot(UUID who,String op,int i) throws Exception { land(who,op,i,i,0,null,0); }
    long wallet(UUID who) throws Exception { return w.call(tx->w.game.market(tx,who)).wallet(); }

    @Test void titleTransferAndRoadChangeProduction() throws Exception {
        assertThat(City.index(-49,64)).isEqualTo(-1);
        assertThat(City.index(-48,64)).isZero();
        assertThat(City.index(-1,79)).isEqualTo(2);
        assertThat(City.index(0,80)).isEqualTo(9);
        assertThat(City.index(47,159)).isEqualTo(35);
        assertThat(City.index(48,159)).isEqualTo(-1);
        assertThatThrownBy(()->lot(a,"claim",6)).hasCauseInstanceOf(IllegalArgumentException.class);
        w.survey=new City.Survey(true,-1L);
        assertThatThrownBy(()->lot(a,"claim",0)).hasCauseInstanceOf(IllegalArgumentException.class);
        int bakery=found(c,BAKERY,0);
        long start=wallet(c),funds=wallet(b);
        lot(b,"claim",6);
        lot(b,"claim",13);
        lot(c,"claim",12);
        assertThat(wallet(c)).isEqualTo(start-City.PRICE);
        assertThatThrownBy(()->land(c,"bind",12,13,bakery,null,0)).hasCauseInstanceOf(IllegalArgumentException.class);
        land(b,"landOffer",13,0,0,c,800);
        long old=city(c).revision();
        assertThat(city(a).lots().get(13).price()).isZero();
        assertThatThrownBy(()->lot(a,"landReject",13)).hasCauseInstanceOf(IllegalArgumentException.class);
        lot(c,"landReject",13);
        land(b,"landOffer",13,0,0,c,800);
        assertThatThrownBy(()->w.call(tx->w.game.city(tx,c).act(tx,"landAccept",old,13,0,0,null,800,id())))
                .hasCauseInstanceOf(IllegalArgumentException.class);
        long version=city(c).revision();
        assertThatThrownBy(()->w.call(tx->{
            w.game.city(tx,c).act(tx,"landAccept",version,13,0,0,null,800,id());
            throw new IllegalStateException("interrupt");
        })).hasCauseInstanceOf(IllegalStateException.class);
        assertThat(wallet(c)).isEqualTo(start-500);
        assertThat(city(b).lots().get(13).owner()).isEqualTo(b);
        land(c,"landAccept",13,0,0,null,800);
        assertThat(wallet(c)).isEqualTo(start-1300);
        assertThat(wallet(b)).isEqualTo(funds-200);
        assertThatThrownBy(()->land(c,"bind",12,13,bakery,null,0)).hasCauseInstanceOf(IllegalArgumentException.class);
        lot(b,"road",6);
        assertThatThrownBy(()->lot(b,"claim",6)).hasCauseInstanceOf(IllegalArgumentException.class);
        restart();
        w.survey=new City.Survey(true,~(1L<<6));
        var titles=w.call(tx->w.game.titles());
        assertThat(City.mayBuild(titles,13,b)).isFalse();
        assertThat(City.mayBuild(titles,13,c)).isTrue();
        assertThat(City.mayBuild(titles,6,b)).isFalse();
        assertThat(City.mayBuild(List.of(),13,c)).isFalse();
        assertThat(city(c).frontage()).doesNotContain(12,13);
        w.survey=new City.Survey(true,-1L);
        assertThat(city(c).frontage()).contains(12).doesNotContain(13);
        var site=new Site(-30,80,99,BAKERY);
        w.call(tx->w.game.equipment(tx,c,bakery,KIT,0,null,id()));
        assertThatThrownBy(()->machine(c,bakery,site,1)).hasCauseInstanceOf(IllegalArgumentException.class);
        land(c,"bind",12,13,bakery,null,0);
        assertThatThrownBy(()->land(c,"bind",12,12,bakery,null,0)).hasCauseInstanceOf(IllegalArgumentException.class);
        machine(c,bakery,site,1);
        assertThatThrownBy(()->lot(c,"unbind",12)).hasCauseInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->land(c,"landOffer",13,0,0,b,400)).hasCauseInstanceOf(IllegalArgumentException.class);
        plan(c,bakery,0,10,30);
        assertThat(board(c).balance(WHEAT)).isEqualTo(-30);
        int farm=found(b,FARM,1),rival=found(d,BAKERY,0);
        line(b,farm,new Site(-200,80,0,FARM));
        run(b,farm,true);
        w.tick(120);
        run(b,farm,false);
        w.tick(20);
        long before=available(farm,WHEAT);
        assertThat(before).isGreaterThanOrEqualTo(110);
        w.call(tx->w.game.order(tx,d,rival,farm,80,43,false,id()));
        assertThatThrownBy(()->w.call(tx->w.game.order(tx,c,bakery,farm,30,43,false,id())))
                .hasCauseInstanceOf(IllegalArgumentException.class);
        w.call(tx->w.game.order(tx,c,bakery,farm,30,46,true,id()));
        var loads=w.call(tx->w.game.network());
        assertThat(loads).extracting(Freight.Edge::used).containsExactly(80L,30L,30L);
        assertThat(available(farm,WHEAT)).isEqualTo(before-110);
        audit("ship",bakery,farm,rival);
        w.tick(40);
        audit("arrive",bakery,farm,rival);
        assertThat(available(bakery,WHEAT)).isEqualTo(30);
        run(c,bakery,true);
        w.tick(40);
        run(c,bakery,false);
        assertThat(w.call(tx->w.game.operations(bakery,-1)).made()).isEqualTo(10);
        audit("finish",bakery,farm,rival);
        w.reconcile();
    }
    void audit(String stage,int bakery,int farm,int rival) throws Exception {
        w.reconcile();
        var costs=w.call(tx->w.game.report(tx,c,bakery)).firm().costs();
        var ops=w.call(tx->w.game.operations(bakery,-1));
        var links=w.call(tx->w.game.network());
        System.out.println("VE22,"+stage+","+w.status().tick()+","+w.call(tx->new SqliteAccounting(w.db).supply().total())
                +","+available(farm,WHEAT)+","+available(rival,WHEAT)+","+available(bakery,WHEAT)+","+ops.made()+","+ops.sold()
                +","+available(bakery,BREAD)+","+costs.wages()+","+costs.purchases()+","+costs.revenue()+","+costs.profit()
                +","+links.get(0).used()+","+links.get(1).used()+","+links.get(2).used()
                +","+city(c).lots().stream().filter(l->l.firm()==bakery).count()
                +","+w.call(tx->w.game.machines().stream().filter(m->m.company()==bakery&&m.site()!=null).count())
                +","+w.call(tx->w.game.report(tx,c,bakery)).mine().units());
    }

    @Test void competingOreRequestsRevalidateAndDoNotIssueTwice() throws Exception {
        int mill=found(b,MILL,0);
        long id=Long.parseLong(w.call(tx->w.game.ore(tx,a).offer(tx,hand(COAL,5),mill,5,30,id())));
        for(String op:List.of("accept","sign")) w.call(tx->w.game.ore(tx,b).reply(tx,id,1,op,0,0,id()));
        assertThatThrownBy(()->w.call(tx->w.game.ore(tx,a).prepare(tx,id,1,hand(ORE,5),id())))
                .hasCauseInstanceOf(IllegalArgumentException.class);
        UUID request=id();
        var first=w.clock.submit(tx->w.game.ore(tx,a).prepare(tx,id,1,hand(COAL,5),request));
        var next=w.clock.submit(tx->w.game.ore(tx,a).prepare(tx,id,1,hand(COAL,5),request));
        var proof=first.get().result().orElseThrow();
        assertThat(next.get().result()).isEmpty();
        restart();
        assertThatThrownBy(()->w.call(tx->w.game.ore(tx,a).prepare(tx,id,1,hand(COAL,5),id())))
                .hasCauseInstanceOf(IllegalArgumentException.class);
        finish(proof,Result.VERIFIED);
        assertThat(available(mill,COAL)).isEqualTo(5);
        assertThat(wallet(a)).isEqualTo(60150);
        long expensive=Long.parseLong(w.call(tx->w.game.ore(tx,a).offer(tx,hand(ORE,64),mill,64,1000,id())));
        for(String op:List.of("accept","sign")) w.call(tx->w.game.ore(tx,b).reply(tx,expensive,1,op,0,0,id()));
        assertThatThrownBy(()->w.call(tx->w.game.ore(tx,a).prepare(tx,expensive,1,hand(ORE,64),id())))
                .hasCauseInstanceOf(IllegalArgumentException.class);
        assertThat(w.call(tx->w.game.report(tx,b,mill)).cash().reserved()).isZero();
    }
    @Test void stockTakenBeforeFinalSignatureAndCancel() throws Exception {
        int bakery=found(d,BAKERY,0),rival=found(c,BAKERY,0);
        run(a,1,true);
        w.tick(40);
        run(a,1,false);
        w.tick(20);
        long project=project(bakery,60,0,3000);
        pack(a,project,"pack",1,60,2400);
        pack(d,project,"select",1,0,0);
        pack(d,project,"approve",0,0,0);
        w.call(tx->w.game.order(tx,c,rival,1,60,40,id()));
        assertThat(view(project).condition()).isEqualTo("sellerStock");
        assertThatThrownBy(()->pack(a,project,"pledge",1,0,0)).hasCauseInstanceOf(IllegalArgumentException.class);
        pack(d,project,"cancel",0,0,0);
        assertThat(view(project).project().state()).isEqualTo("CLOSED");
        assertThat(available(bakery,WHEAT)).isZero();
        w.reconcile();
    }
    @Test void freightRollbackAndContestedLastSlot() throws Exception {
        int farm=found(b,FARM,1),first=found(c,BAKERY,2),second=found(d,BAKERY,2);
        lineWest(farm);
        long stock=available(farm,WHEAT);
        assertThatThrownBy(()->w.call(tx->{
            w.game.order(tx,c,first,farm,60,46,true,id());
            throw new IllegalStateException("interrupt");
        })).hasCauseInstanceOf(IllegalStateException.class);
        assertThat(available(farm,WHEAT)).isEqualTo(stock);
        var empty=w.call(tx->w.game.network());
        assertThat(empty).allMatch(e->e.used()==0);
        var paid=w.clock.submit(tx->w.game.order(tx,c,first,farm,60,43,false,id()));
        var denied=w.clock.submit(tx->w.game.order(tx,d,second,farm,60,43,false,id()));
        paid.get();
        assertThatThrownBy(denied::get).hasCauseInstanceOf(IllegalArgumentException.class);
        assertThat(available(farm,WHEAT)).isEqualTo(stock-60);
        w.tick(20);
        assertThat(available(first,WHEAT)).isEqualTo(60);
        w.reconcile();
    }
}

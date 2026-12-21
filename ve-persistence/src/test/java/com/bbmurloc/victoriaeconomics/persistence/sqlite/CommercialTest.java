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
        String kit=w.call(tx->w.game.equipment(tx,player,f,KIT,0,null,id()));
        machine(player,f,new Site(f,80,10,sector),Integer.parseInt(kit.substring(1)));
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
        assertThat(Cavern.wave(0,0)).isZero();
        assertThat(Cavern.wave(10,11)).isOne();
    }
}

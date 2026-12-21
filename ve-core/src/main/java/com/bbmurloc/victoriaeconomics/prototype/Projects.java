package com.bbmurloc.victoriaeconomics.prototype;

import com.bbmurloc.victoriaeconomics.accounting.Accounting;
import com.bbmurloc.victoriaeconomics.actor.ActorService;
import com.bbmurloc.victoriaeconomics.prototype.PrototypeRepository.*;
import com.bbmurloc.victoriaeconomics.time.EconomicScheduler.Execution;
import java.util.*;
import static com.bbmurloc.victoriaeconomics.prototype.Scenario.*;
import static com.bbmurloc.victoriaeconomics.prototype.Scenario.Sector.*;

public final class Projects {
    public record Project(long id,int buyer,UUID grant,String material,int units,int tools,long budget,
                          long version,boolean signed,String state) {}
    public record Pack(long project,int seller,UUID grant,String good,int units,long total,
                       boolean selected,boolean signed,UUID settlement) {}
    public record View(Project project,List<Pack> packs,long units,long tools,long cost,String condition) {}
    public interface Port {
        List<Project> projects();
        List<Pack> packs(long project);
        void save(Project project);
        void save(Pack pack);
        void withdraw(long project,int seller);
    }
    private final PrototypeRepository store;
    private final Production production;
    private final Accounting money;
    private final ActorService actors;
    private final UUID player;
    Projects(PrototypeRepository store,Production production,Accounting money,ActorService actors,UUID player) {
        this.store=store;
        this.production=production;
        this.money=money;
        this.actors=actors;
        this.player=player;
    }
    private static void require(boolean ok,String key) { if(!ok) throw new IllegalArgumentException(key); }
    private boolean valid(Company f,UUID mandate) {
        return !f.local() && actors.byId(f.actor).status()==ActorService.Status.ACTIVE &&
                store.mandates(f.actor).stream().anyMatch(g->g.id().equals(mandate) && actors.activePlayer(g.player()));
    }
    private UUID grant(Company f) {
        require(!f.local(),"tradeAuthority");
        actors.authorize(player,f.actor,ActorService.Permission.MANAGE_PRODUCTION);
        return store.mandates(f.actor).stream().filter(g->g.player().equals(player) &&
                g.permission()==ActorService.Permission.MANAGE_PRODUCTION).findFirst().orElseThrow().id();
    }
    public List<View> list() { return store.projects().stream().map(this::view).toList(); }
    private View view(Project p) {
        var packs=store.packs(p.id);
        var buyer=store.company(p.buyer);
        long units=0,tools=0,cost=0;
        String problem=valid(buyer,p.grant)?"":"tradeAuthority";
        for(Pack pack:packs) if(pack.selected) {
            if(pack.good.equals(TOOL)) tools+=pack.units; else units+=pack.units;
            cost=Math.addExact(cost,pack.total);
            var seller=store.company(pack.seller);
            if(!valid(seller,pack.grant)||seller.district!=buyer.district||!production.canTrade(seller,buyer.actor,PROCUREMENT))
                problem="tradeAuthority";
            if(production.available(seller.actor,pack.good)<pack.units) problem="sellerStock";
        }
        long occupied=store.machines().stream().filter(m->m.company()==p.buyer).count()
                +store.cargo().stream().filter(m->m.buyer()==p.buyer&&m.good().equals(TOOL)).count();
        if(tools+occupied>MACHINES || units>0 && !production.room(buyer,p.material,units)) problem="buyerRoom";
        if(cost>money.account(buyer.actor).available()-buyer.policy.cash()) problem="buyerCash";
        if(cost>p.budget) problem="overBudget";
        if(units!=p.units || tools!=p.tools) problem="coverage";
        return new View(p,packs,units,tools,cost,p.state.equals("OPEN")?problem:p.state);
    }

    public String create(Execution tx,int firm,int units,int tools,long budget,UUID request) {
        return ActorService.playerRequest(player,request).apply(tx,"p19/create",()->{
            var f=store.company(firm);
            require(units>=0 && units<=FARM.capacity && tools>=0 && tools<=MACHINES && units+tools>0 &&
                    budget>0 && budget<=supply() && (tools==0 || firm>2 && f.sector!=WORKS)
                    && (units==0 || f.sector==BAKERY || f.sector==WORKS),"Order terms");
            require(store.projects().stream().noneMatch(p->p.buyer==firm && p.state.equals("OPEN")),"exists");
            var p=new Project(tx.sequence(),firm,grant(f),f.sector.material(),units,tools,budget,tx.sequence(),false,"OPEN");
            store.save(p);
            tx.recordIntent("p19/create/"+p.id,player+"/"+p);
            return ""+p.id;
        },firm,units,tools,budget);
    }

    public String act(Execution tx,long id,long version,String op,int firm,int units,long total,UUID request) {
        return ActorService.playerRequest(player,request).apply(tx,"p19/project",()->{
            var p=store.projects().stream().filter(x->x.id==id && x.version==version && x.state.equals("OPEN"))
                    .findFirst().orElseThrow(()->new IllegalArgumentException("staleQuote"));
            var buyer=store.company(p.buyer);
            var packs=store.packs(id);
            Pack old=packs.stream().filter(x->x.seller==firm).findFirst().orElse(null);
            boolean signed=p.signed;
            String state="OPEN";
            long next=version;
            if(op.equals("cancel") || op.equals("select") || op.equals("approve"))
                require(grant(buyer).equals(p.grant) || op.equals("cancel"),"tradeAuthority");
            if(op.equals("select") || op.equals("cancel") || old!=null && old.selected && (op.equals("pack") || op.equals("drop"))) {
                signed=false;
                next=tx.sequence();
                for(var pack:packs) if(pack.signed) store.save(change(pack,pack.selected,false,null));
            }
            switch(op) {
                case "cancel" -> state="CLOSED";
                case "select" -> {
                    require(old!=null,"staleQuote");
                    store.save(change(old,!old.selected,false,null));
                }
                case "pack" -> {
                    var f=store.company(firm);
                    require(firm!=p.buyer && f.district==buyer.district && units>0 && total>=units &&
                            (f.sector==WORKS ? units<=p.tools : f.sector.good.equals(p.material)&&units<=p.units)
                            && total<=MAX_QUOTE*units,"Order terms");
                    require(production.available(f.actor,f.sector.good)>=units,"sellerStock");
                    store.save(new Pack(id,firm,grant(f),f.sector.good,units,total,false,false,null));
                }
                case "drop" -> {
                    grant(store.company(firm));
                    require(old!=null,"staleQuote");
                    store.withdraw(id,firm);
                }
                case "pledge","approve" -> {
                    if(op.equals("approve")) signed=true;
                    else {
                        require(old!=null && old.selected && grant(store.company(firm)).equals(old.grant),"tradeAuthority");
                        store.save(change(old,true,true,null));
                    }
                    var current=view(p);
                    require(current.condition.isEmpty(),current.condition);
                    if(signed && current.packs.stream().allMatch(x->!x.selected || x.signed)) {
                        for(var pack:current.packs) if(pack.selected) {
                            var seller=store.company(pack.seller);
                            UUID settlement;
                            if(pack.good.equals(TOOL)) {
                                settlement=production.equipmentLot(tx,seller,buyer,pack.units,pack.total);
                            } else settlement=production.deliver(tx,seller,buyer,pack.units,pack.total);
                            store.save(seller);
                            store.save(change(pack,true,true,settlement));
                        }
                        store.save(buyer);
                        state="FILLED";
                    }
                }
                default -> throw new IllegalArgumentException("Order terms");
            }
            store.save(new Project(id,p.buyer,p.grant,p.material,p.units,p.tools,p.budget,next,signed,state));
            tx.recordIntent("p19/project/"+tx.sequence(),player+"/"+id+"/"+version+"/"+op+"/"+firm+"/"+units+"/"+total+"/"+state);
            return ""+id;
        },id,version,op,firm,units,total);
    }
    private Pack change(Pack p,boolean selected,boolean signed,UUID receipt) {
        return new Pack(p.project,p.seller,p.grant,p.good,p.units,p.total,selected,signed,receipt);
    }
}

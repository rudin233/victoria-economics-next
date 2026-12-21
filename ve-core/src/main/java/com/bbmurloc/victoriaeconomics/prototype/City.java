package com.bbmurloc.victoriaeconomics.prototype;

import com.bbmurloc.victoriaeconomics.accounting.Accounting;
import com.bbmurloc.victoriaeconomics.actor.ActorService;
import com.bbmurloc.victoriaeconomics.prototype.PrototypeRepository.Site;
import com.bbmurloc.victoriaeconomics.time.EconomicScheduler.Execution;
import java.util.*;
import java.util.function.Supplier;

/** One city per isolated overworld database. Titles do not imply ownership of machines. */
public final class City {
    public static final long PRICE=500;
    public record Survey(boolean protectedWorld,long walkable) {
        public static final Survey CLOSED=new Survey(false,0);
        boolean open(int i) { return protectedWorld && (walkable & (1L<<i))!=0; }
    }
    public interface Port {
        List<Lot> titles();
        void save(Lot lot);
    }
    public record Lot(int id,UUID owner,boolean road,long space,int firm,long version,UUID target,long price) {
        Lot visible(UUID viewer) {
            return viewer.equals(owner)||viewer.equals(target)?this:new Lot(id,owner,road,space,firm,version,null,0);
        }
    }
    public record MapView(long revision,List<Lot> lots,Set<Integer> roads,Set<Integer> frontage,boolean enabled) {}
    public static int index(int x,int z) {
        int a=Math.floorDiv(x,16)+3,b=Math.floorDiv(z,16)-4;
        return a>=0&&a<6&&b>=0&&b<6?b*6+a:-1;
    }
    public static int x(int i) { return i%6-3; }
    public static int z(int i) { return i/6+4; }
    private static boolean adjacent(int a,int b) {
        return Math.abs(x(a)-x(b))+Math.abs(z(a)-z(b))==1;
    }
    static List<Lot> lots(Port store) {
        var lots=new ArrayList<Lot>();
        for(int i=0;i<36;i++) lots.add(new Lot(i,null,i<6,0,0,0,null,0));
        for(var lot:store.titles()) lots.set(lot.id,lot);
        return List.copyOf(lots);
    }
    private static Set<Integer> connected(List<Lot> lots,Survey survey) {
        var roads=new HashSet<Integer>();
        if(survey.open(0)) roads.add(0);
        var queue=new ArrayDeque<>(roads);
        while(!queue.isEmpty()) {
            int head=queue.remove();
            for(var l:lots) if(l.road&&survey.open(l.id)&&adjacent(l.id,head)&&roads.add(l.id)) queue.add(l.id);
        }
        return Set.copyOf(roads);
    }
    private static boolean frontage(Lot lot,Set<Integer> roads) {
        return !lot.road&&roads.stream().anyMatch(r->adjacent(lot.id,r));
    }
    static boolean permits(PrototypeRepository store,ActorService actors,Survey survey,int firm,Site site) {
        int i=index(site.x(),site.z());
        if(i<0||!store.commercialMode()) return true;
        var lots=lots(store);
        var lot=lots.get(i);
        if(lot.space==0||lot.firm!=firm||!lot.owner.equals(new Governance(store,actors).manager(store.company(firm).actor))) return false;
        var roads=connected(lots,survey);
        return lots.stream().anyMatch(l->l.space==lot.space&&frontage(l,roads));
    }
    private final PrototypeRepository store;
    private final ActorService actors;
    private final Accounting money;
    private final UUID player,account;
    private final Supplier<Survey> survey;
    City(PrototypeRepository store,ActorService actors,Accounting money,UUID player,UUID account,Supplier<Survey> survey) {
        this.store=store;
        this.actors=actors;
        this.money=money;
        this.player=player;
        this.account=account;
        this.survey=survey;
    }
    public MapView view() {
        var lots=lots(store);
        var world=survey.get();
        var roads=connected(lots,world);
        var access=new HashSet<Integer>();
        for(var l:lots) if(frontage(l,roads)) access.add(l.id);
        return new MapView(lots.stream().mapToLong(Lot::version).max().orElseThrow(),
                lots.stream().map(l->l.visible(player)).toList(),roads,Set.copyOf(access),world.protectedWorld);
    }
    private static void check(boolean ok) {
        if(!ok) throw new IllegalArgumentException("landConflict");
    }
    private boolean occupied(int id) {
        return store.machines().stream().map(m->m.site()).filter(Objects::nonNull).anyMatch(s->index(s.x(),s.z())==id);
    }
    private void pay(Execution tx,UUID to,long price) {
        UUID trade=UUID.randomUUID();
        money.reserveTrade(tx,account,trade,price);
        money.consumeTrade(tx,account,to,trade,price);
        tx.recordIntent("p22/pay/"+trade,account+"/"+to+"/"+price+"/"+tx.sequence());
    }
    public String act(Execution tx,String op,long revision,int i,int end,int firm,UUID target,long price,UUID request) {
        return ActorService.playerRequest(player,request).apply(tx,"p22/title",()->{
            var map=view();
            check(map.enabled&&revision==map.revision&&i>=0&&i<36);
            var lot=lots(store).get(i);
            check(!lot.road);
            boolean owner=player.equals(lot.owner);
            long version=tx.sequence();
            if(op.equals("bind")) {
                check(end>=0&&end<36&&firm>2);
                var f=store.company(firm);
                check(!f.local()&&f.district==0&&player.equals(new Governance(store,actors).manager(f.actor)));
                actors.authorize(player,f.actor,ActorService.Permission.MANAGE_PRODUCTION);
                var rect=map.lots.stream().filter(l->(x(l.id)-x(i))*(x(l.id)-x(end))<=0
                        &&(z(l.id)-z(i))*(z(l.id)-z(end))<=0).toList();
                check(rect.stream().allMatch(l->player.equals(l.owner)&&l.space==0&&l.target==null&&!occupied(l.id)));
                if(rect.stream().noneMatch(l->map.frontage.contains(l.id))) throw new IllegalArgumentException("roadMissing");
                for(var l:rect) store.save(new Lot(l.id,player,false,version,firm,version,null,0));
            } else if(op.equals("unbind")) {
                check(owner&&lot.space!=0);
                var space=map.lots.stream().filter(l->l.space==lot.space).toList();
                check(space.stream().noneMatch(l->occupied(l.id)));
                for(var l:space) store.save(new Lot(l.id,player,false,0,0,version,null,0));
            } else {
                check(lot.space==0&&!occupied(i));
                Lot next=switch(op) {
                    case "claim" -> {
                        check(lot.owner==null);
                        pay(tx,store.region().orElseThrow().treasury(),PRICE);
                        yield new Lot(i,player,false,0,0,version,null,0);
                    }
                    case "landOffer" -> {
                        check(owner&&target!=null&&!player.equals(target)&&price>0&&price<=Scenario.MAX_QUOTE);
                        yield new Lot(i,player,false,0,0,version,target,price);
                    }
                    case "landReject" -> {
                        check(lot.target!=null&&(owner||player.equals(lot.target)));
                        yield new Lot(i,lot.owner,false,0,0,version,null,0);
                    }
                    case "landAccept" -> {
                        check(player.equals(lot.target)&&price==lot.price);
                        pay(tx,actors.personal(tx,lot.owner,UUID.randomUUID()).id(),price);
                        yield new Lot(i,player,false,0,0,version,null,0);
                    }
                    case "road" -> {
                        check(owner&&lot.target==null&&survey.get().open(i));
                        yield new Lot(i,null,true,0,0,version,null,0);
                    }
                    default -> throw new IllegalArgumentException("landConflict");
                };
                store.save(next);
            }
            tx.recordIntent("p22/title/"+version,player+"/"+op+"/"+lot+"/"+end+"/"+firm+"/"+target+"/"+price+"/"+revision);
            return ""+version;
        },op,revision,i,end,firm,String.valueOf(target),price);
    }

    public static boolean mayBuild(List<Lot> snapshot,int i,UUID player) {
        return player!=null&&i>=0&&i<36&&snapshot.size()==36&&snapshot.get(i).id==i
                &&!snapshot.get(i).road&&player.equals(snapshot.get(i).owner);
    }
}

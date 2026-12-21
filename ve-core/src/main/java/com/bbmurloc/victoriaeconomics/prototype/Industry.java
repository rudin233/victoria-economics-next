package com.bbmurloc.victoriaeconomics.prototype;

import com.bbmurloc.victoriaeconomics.actor.ActorService;
import com.bbmurloc.victoriaeconomics.time.EconomicScheduler.Execution;
import java.util.*;
import static com.bbmurloc.victoriaeconomics.actor.ActorService.Permission.MANAGE_PRODUCTION;
import static com.bbmurloc.victoriaeconomics.prototype.Scenario.*;

public final class Industry {
    public interface Port {
        List<Plan> plans();
        List<Link> links();
        void save(Plan plan);
        void save(Link link);
    }
    public record Plan(int firm,UUID mandate,long version,int supply,int demand,boolean fuel) {}
    public record Node(int firm,long version,String output,int supply,String input,int demand) {}
    public record Link(int seller,int buyer,long version,int partner,String state) {}
    public record Board(List<Node> nodes,List<Link> links) {
        public Node node(int f) {
            return nodes.stream().filter(n->n.firm==f).findFirst().orElseThrow(()->new IllegalArgumentException("stalePlan"));
        }
        public long balance(String good) {
            return nodes.stream().mapToLong(n->(n.output.equals(good)?n.supply:0)-(n.input.equals(good)?n.demand:0)).sum();
        }
    }
    private final PrototypeRepository store;
    private final UUID player;
    private final ActorService actors;
    Industry(PrototypeRepository store,ActorService actors,UUID player) {
        this.store=store;
        this.actors=actors;
        this.player=player;
    }
    private static void check(boolean ok) {
        if(!ok) throw new IllegalArgumentException("stalePlan");
    }
    private UUID authorize(PrototypeRepository.Company f) {
        check(!f.local());
        actors.authorize(player,f.actor,MANAGE_PRODUCTION);
        return store.mandates(f.actor).stream().filter(g->g.player().equals(player)&&g.permission()==MANAGE_PRODUCTION)
                .findFirst().orElseThrow().id();
    }
    public Board board(int district) {
        var nodes=new ArrayList<Node>();
        var mine=new HashSet<Integer>();
        var live=new HashSet<Integer>();
        var plans=new HashMap<Integer,Plan>();
        for(var p:store.plans()) plans.put(p.firm,p);
        for(var f:store.companies()) {
            if(f.local()||f.district!=district) continue;
            Plan p=plans.get(f.number);
            var grants=store.mandates(f.actor);
            if(grants.stream().anyMatch(g->g.permission()==MANAGE_PRODUCTION && g.player().equals(player))) mine.add(f.number);
            boolean published=p!=null && (p.supply>0||p.demand>0) && actors.byId(f.actor).status()==ActorService.Status.ACTIVE
                    && grants.stream().anyMatch(g->g.id().equals(p.mandate)&&actors.activePlayer(g.player()));
            if(published) live.add(f.number);
            nodes.add(new Node(f.number,p==null?0:p.version,f.sector.good,published?p.supply:0,
                    published&&p.fuel?COAL:f.sector.material(),published?p.demand:0));
        }
        return new Board(List.copyOf(nodes),store.links().stream()
                .filter(l->live.contains(l.seller)&&live.contains(l.buyer)&&(mine.contains(l.seller)||mine.contains(l.buyer))).toList());
    }
    public String publish(Execution tx,int firm,long version,int supply,int demand,boolean fuel,UUID request) {
        return ActorService.playerRequest(player,request).apply(tx,"p21/plan",()->{
            var f=store.company(firm);
            UUID mandate=authorize(f);
            check(board(f.district).node(firm).version==version);
            check(supply>=0&&supply<=9999 && demand>=0&&demand<=9999 && (!fuel||f.sector==Sector.MILL)
                    && (demand==0||!f.sector.material().isEmpty()) && f.sector!=Sector.MINE && f.sector!=Sector.PIT);
            var plan=new Plan(firm,mandate,tx.sequence(),supply,demand,fuel);
            store.save(plan);
            tx.recordIntent("p21/plan/"+tx.sequence(),player+"/"+plan);
            return ""+plan.version;
        },firm,version,supply,demand,fuel);
    }
    public String link(Execution tx,int firm,int other,long own,long peer,long version,String op,UUID request) {
        return ActorService.playerRequest(player,request).apply(tx,"p21/link",()->{
            var company=store.company(firm);
            authorize(company);
            var board=board(company.district);
            Node a=board.node(firm),b=board.node(other);
            check(a.version==own && b.version==peer && firm!=other);
            Node s=a.output.equals(b.input)?a:b, d=s==a?b:a;
            check(s.output.equals(d.input)&&s.supply>0&&d.demand>0);
            var old=board.links.stream().filter(l->l.seller==s.firm&&l.buyer==d.firm).findFirst().orElse(null);
            check(version==(old==null?0:old.version));
            boolean open=old!=null&&old.state.equals("invite");
            boolean active=old!=null&&old.state.equals("cooperate");
            check(switch(op) {
                case "invite" -> !open&&!active;
                case "cooperate","decline" -> open&&old.partner==firm;
                case "disconnect21" -> active||open;
                default -> false;
            });
            var next=new Link(s.firm,d.firm,tx.sequence(),other,op);
            store.save(next);
            tx.recordIntent("p21/link/"+tx.sequence(),player+"/"+own+"/"+peer+"/"+next);
            return ""+next.version;
        },firm,other,own,peer,version,op);
    }
}

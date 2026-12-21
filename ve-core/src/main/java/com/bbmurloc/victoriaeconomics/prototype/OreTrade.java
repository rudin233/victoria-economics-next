package com.bbmurloc.victoriaeconomics.prototype;

import com.bbmurloc.victoriaeconomics.accounting.Accounting;
import com.bbmurloc.victoriaeconomics.actor.ActorService;
import com.bbmurloc.victoriaeconomics.prototype.PrototypeRepository.Company;
import com.bbmurloc.victoriaeconomics.time.EconomicScheduler.Execution;
import java.util.*;
import static com.bbmurloc.victoriaeconomics.prototype.Scenario.*;

/** Restricted one-way sale. Only a newly committed prepare may issue a physical instruction. */
public final class OreTrade {
    public enum State { OFFER, AGREED, SIGNED, PREPARED, REVIEW, DONE, CLOSED }
    public enum Result { UNCHANGED, VERIFIED, UNKNOWN }
    public record Hand(String good,int slot,int count,boolean eligible) {
        public boolean covers(String id,int units) {
            return eligible && slot>=0 && slot<9 && good.equals(id) && count>=units && count<=64;
        }
    }
    public record Deal(long id,UUID seller,UUID owner,int firm,UUID manager,UUID mandate,String good,
                       int units,long price,UUID proposer,int version,State state,UUID operation,int slot,int original) {
        public long total() { return Math.multiplyExact(units,price); }
        Deal next(State status,UUID op,int index,int count) {
            return new Deal(id,seller,owner,firm,manager,mandate,good,units,price,proposer,version,status,op,index,count);
        }
    }
    public record View(Deal deal,boolean authority,boolean space,boolean cash,boolean hand) {}
    public interface Port {
        List<Deal> ores(UUID player);
        Deal ore(long id);
        void save(Deal deal);
        long inbound(int firm,String good);
        boolean oreLocked(int firm);
        boolean blocked(UUID player);
    }
    private final PrototypeRepository store;
    private final ActorService actors;
    private final Accounting money;
    private final Production production;
    private final UUID player,owner;

    OreTrade(PrototypeRepository store,ActorService actors,Accounting money,Production production,UUID player,UUID owner) {
        this.store=store;
        this.actors=actors;
        this.money=money;
        this.production=production;
        this.player=player;
        this.owner=owner;
    }

    private static void require(boolean ok,String key) { if (!ok) throw new IllegalArgumentException(key); }
    private ActorService.Grant grant(Company f) {
        return store.mandates(f.actor).stream().filter(g -> g.permission()==ActorService.Permission.MANAGE_PRODUCTION)
                .findFirst().orElse(null);
    }
    private View inspect(Deal d,Hand hand) {
        Company f=store.company(d.firm);
        var g=grant(f);
        boolean valid=g!=null && g.id().equals(d.mandate) && g.player().equals(d.manager)
                && actors.activePlayer(d.manager) && actors.activePlayer(d.seller)
                && actors.byId(f.actor).status()==ActorService.Status.ACTIVE
                && f.district==0 && !f.local() && f.sector==Sector.MILL && f.sector.needs(d.good);
        return new View(d,valid,production.room(f,d.good,d.units),
                money.account(f.actor).available()-f.policy.cash()>=d.total(),player.equals(d.seller)&&hand.covers(d.good,d.units));
    }
    public List<View> list(Hand hand) {
        return store.ores(player).stream().map(d->inspect(d,hand)).toList();
    }
    private void terms(int q,long price) {
        require(q>0 && q<=64 && price>0 && price<=MAX_QUOTE,"Order terms");
    }

    public String offer(Execution tx,Hand hand,int number,int q,long price,UUID request) {
        return ActorService.playerRequest(player,request).apply(tx,"p18/offer",()->{
            terms(q,price);
            require((ORE.equals(hand.good)||COAL.equals(hand.good)) && hand.covers(hand.good,q),"oreHand");
            var f=store.company(number);
            var g=grant(f);
            require(g!=null && !g.player().equals(player) && !store.blocked(player),"tradeAuthority");
            var d=new Deal(tx.sequence(),player,owner,number,g.player(),g.id(),hand.good,q,price,player,1,State.OFFER,null,-1,0);
            require(inspect(d,hand).authority,"tradeAuthority");
            return record(tx,d);
        },number,hand.good,q,price);
    }

    public String reply(Execution tx,long id,int version,String op,int q,long price,UUID request) {
        return ActorService.playerRequest(player,request).apply(tx,"p18/reply",()->{
            var d=store.ore(id);
            require(d.version==version && (d.seller.equals(player)||d.manager.equals(player))
                    && d.state.ordinal()<=State.SIGNED.ordinal(),"staleQuote");
            var view=inspect(d,new Hand("",-1,0,false));
            require(view.authority || op.equals("end") && player.equals(d.seller),"tradeAuthority");
            if (op.equals("end")) return record(tx,d.next(State.CLOSED,null,-1,0));
            if (op.equals("sign")) {
                require(d.state==State.AGREED && player.equals(d.manager),"staleQuote");
                return record(tx,d.next(State.SIGNED,null,-1,0));
            }
            require(d.state==State.OFFER && !player.equals(d.proposer),"staleQuote");
            if (op.equals("accept")) return record(tx,d.next(State.AGREED,null,-1,0));
            require(op.equals("counter"),"staleQuote");
            terms(q,price);
            return record(tx,new Deal(id,d.seller,d.owner,d.firm,d.manager,d.mandate,d.good,q,price,player,
                    Math.incrementExact(version),State.OFFER,null,-1,0));
        },id,version,op,q,price);
    }

    public Optional<Deal> prepare(Execution tx,long id,int version,Hand hand,UUID request) {
        var issued=new ArrayList<Deal>();
        ActorService.playerRequest(player,request).apply(tx,"p18/prepare",()->{
            var d=store.ore(id);
            require(player.equals(d.seller)&&owner.equals(d.owner)&&d.version==version&&d.state==State.SIGNED,"staleQuote");
            var v=inspect(d,hand);
            require(v.hand,"oreHand");
            require(v.authority&&v.cash&&v.space&&!store.blocked(player),"unmet");
            UUID op=UUID.randomUUID();
            var f=store.company(d.firm);
            money.reserveTrade(tx,f.actor,op,d.total());
            var ready=d.next(State.PREPARED,op,hand.slot,hand.count);
            issued.add(ready);
            return record(tx,ready);
        },id,version);
        return issued.stream().findFirst();
    }

    public void finish(Execution tx,Deal proof,Result result) {
        Deal d=store.ore(proof.id);
        if (d.state!=State.PREPARED || !d.equals(proof) || !d.seller.equals(player)) return;
        var f=store.company(d.firm);
        var key=production.key(f.actor,d.good);
        switch (result) {
            case UNKNOWN -> record(tx,d.next(State.REVIEW,d.operation,d.slot,d.original));
            case UNCHANGED -> {
                money.releaseTrade(tx,f.actor,d.operation,d.total());
                record(tx,d.next(State.SIGNED,null,-1,0));
            }
            case VERIFIED -> {
                actors.authorize(d.manager,f.actor,ActorService.Permission.MANAGE_PRODUCTION);
                production.stock.receiveOre(tx,key,d.operation,d.units);
                money.consumeTrade(tx,f.actor,d.owner,d.operation,d.total());
                production.expense(tx,f,d.good,d.total());
                store.save(f);
                record(tx,d.next(State.DONE,d.operation,d.slot,d.original));
            }
        }
    }

    private String record(Execution tx,Deal d) {
        store.save(d);
        tx.recordIntent("p18/ore/"+tx.sequence(),player+"/"+d);
        return Long.toString(d.id);
    }
}

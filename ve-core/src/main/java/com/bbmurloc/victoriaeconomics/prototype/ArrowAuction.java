package com.bbmurloc.victoriaeconomics.prototype;

import com.bbmurloc.victoriaeconomics.accounting.Accounting;
import com.bbmurloc.victoriaeconomics.actor.ActorService;
import com.bbmurloc.victoriaeconomics.prototype.HexBoard.Arrow;
import com.bbmurloc.victoriaeconomics.time.EconomicScheduler.Execution;
import java.util.*;

/** Two lots share a deadline, never a hold. Prices are minor units for a whole pack. */
public final class ArrowAuction {
    public record Sale(long id, int round, long due, List<Arrow> bag, int offset) {
        public List<Arrow> lot(int lot) { return bag.subList(offset + lot * 3, offset + lot * 3 + 3); }
    }
    public record Bid(int lot, UUID player, UUID actor, long amount, UUID hold, long sequence) {}
    public record Reveal(long sale, int round, int lot, UUID player, long amount, long paid) {}
    public record View(long sale, int round, long due, List<Arrow> packs, List<Long> mine, List<Reveal> publicBids) {}
    public interface Port {
        Optional<Sale> auction();
        void save(Sale sale);
        void finishSale(long id, boolean cancelled);
        List<Bid> bids(long sale);
        void replaceBid(long sale, Bid bid);
        void reveal(Reveal result);
        List<Reveal> published();
        void add(UUID player, Arrow arrow, int change);
        Map<Arrow,Integer> arrows(UUID player);
    }

    private final PrototypeRepository store;
    private final Accounting money;
    private final ActorService actors;
    ArrowAuction(PrototypeRepository store, Accounting money, ActorService actors) {
        this.store = store;
        this.money = money;
        this.actors = actors;
    }

    void begin(Execution tx, Sale previous) {
        int offset = previous == null ? 0 : (previous.offset + 6) % 18;
        var bag = new ArrayList<Arrow>();
        if (offset == 0) {
            for (int i = 0; i < 3; i++) bag.addAll(List.of(Arrow.values()));
            Collections.shuffle(bag, new java.security.SecureRandom());
        } else bag.addAll(previous.bag);
        store.save(new Sale(tx.sequence(), 1, Math.addExact(tx.at().tick(), Scenario.PERIOD), List.copyOf(bag), offset));
    }

    View view(UUID player) {
        var live = store.auction();
        var history = store.published();
        if (live.isEmpty()) return new View(0,0,0,List.of(),List.of(),history);
        Sale s = live.get();
        var mine = new ArrayList<>(List.of(0L,0L));
        for (Bid b : store.bids(s.id)) if (b.player.equals(player)) mine.set(b.lot,b.amount);
        return new View(s.id,s.round,s.due,s.bag.subList(s.offset,s.offset+6),List.copyOf(mine),history);
    }

    String bid(Execution tx, UUID player, UUID actor, long id, int round, int lot, long amount, UUID request) {
        return ActorService.playerRequest(player,request).apply(tx,"p17/bid",() -> {
            Sale s = store.auction().orElseThrow(() -> new IllegalArgumentException("staleSale"));
            if (s.id != id || s.round != round || lot < 0 || lot > 1) throw new IllegalArgumentException("staleSale");
            if (amount != 0 && amount < 100) throw new IllegalArgumentException("bidFloor");
            actors.authorize(player, actor, ActorService.Permission.ACCOUNT_TRANSFER);
            var old = store.bids(id).stream().filter(b -> b.lot == lot && b.player.equals(player)).findFirst();
            if (amount > Math.addExact(money.account(actor).available(), old.map(Bid::amount).orElse(0L)))
                throw new IllegalArgumentException("bidCash");
            old.ifPresent(b -> money.releaseTrade(tx,actor,b.hold,b.amount));
            UUID hold = UUID.randomUUID();
            if (amount > 0) money.reserveTrade(tx,actor,hold,amount);
            store.replaceBid(id,new Bid(lot,player,actor,amount,hold,tx.sequence()));
            tx.recordIntent("p17/bid/" + tx.sequence(), id + "/" + round + "/" + lot + "/" + player + "/" + hold);
            return "OK";
        },id,round,lot,amount);
    }

    void cancel(Execution tx) {
        store.auction().ifPresent(s -> {
            for (Bid b : store.bids(s.id)) money.releaseTrade(tx,b.actor,b.hold,b.amount);
            store.finishSale(s.id,true);
            tx.recordIntent("p17/cancel/" + s.id, Long.toString(tx.sequence()));
        });
    }

    void pulse(Execution tx) {
        Sale s = store.auction().orElse(null);
        if (s == null) { begin(tx,null); return; }
        if (s.due != tx.at().tick()) throw new IllegalStateException("Auction clock mismatch");
        var bids = store.bids(s.id);
        UUID treasury = store.region().orElseThrow().treasury();
        for (int lot : List.of(0,1)) {
            var ranked = bids.stream().filter(b -> b.lot == lot && actors.activePlayer(b.player)
                    && actors.byId(treasury).status() == ActorService.Status.ACTIVE)
                    .sorted(Comparator.comparingLong(Bid::amount).reversed().thenComparingLong(Bid::sequence)).toList();
            for (Bid b : bids) {
                if (b.lot != lot) continue;
                long paid = 0;
                if (s.round == 3 && !ranked.isEmpty() && b.equals(ranked.getFirst())) {
                    paid = ranked.size() == 1 ? 100 : ranked.get(1).amount;
                    money.consumeTrade(tx,b.actor,treasury,b.hold,paid);
                    for (Arrow arrow : s.lot(lot)) store.add(b.player,arrow,1);
                }
                if (s.round == 3 && paid < b.amount) money.releaseTrade(tx,b.actor,b.hold,b.amount-paid);
                if (ranked.contains(b)) store.reveal(new Reveal(s.id,s.round,lot,b.player,b.amount,paid));
            }
        }
        tx.recordIntent("p17/round/" + s.id + "/" + s.round, Long.toString(s.due));
        if (s.round < 3) store.save(new Sale(s.id,s.round+1,Math.addExact(s.due,Scenario.PERIOD),s.bag,s.offset));
        else {
            store.finishSale(s.id,false);
            begin(tx,s);
        }
    }
}

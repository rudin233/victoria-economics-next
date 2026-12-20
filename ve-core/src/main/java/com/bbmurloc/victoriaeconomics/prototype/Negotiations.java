package com.bbmurloc.victoriaeconomics.prototype;

import com.bbmurloc.victoriaeconomics.accounting.Accounting;
import com.bbmurloc.victoriaeconomics.actor.ActorService;
import com.bbmurloc.victoriaeconomics.actor.ActorService.*;
import com.bbmurloc.victoriaeconomics.prototype.PrototypeRepository.Company;
import com.bbmurloc.victoriaeconomics.time.EconomicScheduler.Execution;
import java.util.*;

import static com.bbmurloc.victoriaeconomics.prototype.Scenario.*;

/** A quote binds two specific mandates. Reappointment never revives an old signature. */
public final class Negotiations {
    public enum State { OFFERED, AGREED, CLOSED, FILLED }
    public enum Reply { COUNTER, ACCEPT, END, SIGN }
    public record Party(int number, UUID actor, UUID player, UUID grant) {}
    public record Quote(long id, Party seller, Party buyer, String good, long units, long price,
                        UUID proposer, int version, State state, boolean sold, boolean bought, UUID settlement) {
        public long total() { return Math.multiplyExact(units, price); }
        public boolean open() { return state == State.OFFERED || state == State.AGREED; }
        public boolean signed(UUID player) { return player.equals(seller.player) ? sold : bought; }
    }
    public record Check(boolean authority, boolean terms, boolean stock, boolean funds, boolean space) {
        public boolean ready() { return authority && terms && stock && funds && space; }
    }
    public record View(Quote quote, Check check) {}
    public interface Port {
        void save(Quote quote);
        Optional<Quote> quote(long id);
        List<Quote> quotes(UUID player, long before);
    }

    private final PrototypeRepository store;
    private final ActorService actors;
    private final Accounting money;
    private final Production production;

    Negotiations(PrototypeRepository store, ActorService actors, Accounting money, Production production) {
        this.store = store;
        this.actors = actors;
        this.money = money;
        this.production = production;
    }

    private Party manager(Company f) {
        if (f.local() || f.number > FIRMS || actors.byId(f.actor).status() != Status.ACTIVE) return null;
        return store.mandates(f.actor).stream().filter(g -> g.permission() == Permission.MANAGE_PRODUCTION
                && actors.activePlayer(g.player())).map(g -> new Party(f.number, f.actor, g.player(), g.id()))
                .findFirst().orElse(null);
    }

    private Check check(Quote q, Company seller, Company buyer) {
        boolean legal = q.seller.equals(manager(seller)) && q.buyer.equals(manager(buyer))
                && production.canTrade(seller, buyer.actor, PROCUREMENT);
        return new Check(legal, seller.district == buyer.district && seller.sector.good.equals(q.good)
                && buyer.sector.needs(q.good) && valid(q.units, q.price),
                production.available(seller.actor, q.good) >= q.units,
                money.account(buyer.actor).available() - buyer.policy.cash() >= q.total(),
                production.room(buyer, q.good, q.units));
    }

    public List<View> list(UUID player, long before) {
        var result = new ArrayList<View>();
        for (var q : store.quotes(player, before)) {
            Company s = store.company(q.seller.number), b = store.company(q.buyer.number);
            if (player.equals(q.seller.player) && q.seller.equals(manager(s))
                    || player.equals(q.buyer.player) && q.buyer.equals(manager(b)))
                result.add(new View(q, check(q, s, b)));
        }
        return List.copyOf(result);
    }

    private static boolean valid(long units, long price) {
        return units > 0 && units <= Sector.FARM.capacity && price > 0 && price <= MAX_QUOTE;
    }

    public String offer(Execution tx, UUID player, int seller, int buyer, long units, long price, UUID request) {
        return ActorService.playerRequest(player, request).apply(tx, "p17/offer", () -> {
            Company s = store.company(seller), b = store.company(buyer);
            Party a = manager(s), z = manager(b);
            if (a == null || z == null || a.player.equals(z.player)
                    || !player.equals(a.player) && !player.equals(z.player)) throw new IllegalArgumentException("tradeAuthority");
            var q = new Quote(tx.sequence(), a, z, s.sector.good, units, price, player, 1, State.OFFERED, false, false, null);
            if (!valid(units, price) || !check(q, s, b).terms) throw new IllegalArgumentException("Order terms");
            if (!production.canTrade(s, b.actor, PROCUREMENT)) throw new IllegalArgumentException("tradeAuthority");
            return record(tx, player, q);
        }, seller, buyer, units, price);
    }

    public String reply(Execution tx, UUID player, long id, int version, Reply op, long units, long price, UUID request) {
        return ActorService.playerRequest(player, request).apply(tx, "p17/reply", () -> {
            var q = store.quote(id).orElseThrow(() -> new IllegalArgumentException("staleQuote"));
            boolean seller = player.equals(q.seller.player);
            if (!seller && !player.equals(q.buyer.player)) throw new IllegalArgumentException("staleQuote");
            Company s = store.company(q.seller.number), b = store.company(q.buyer.number);
            var checks = check(q, s, b);
            if (!(seller ? q.seller.equals(manager(s)) : q.buyer.equals(manager(b)))
                    || op != Reply.END && !checks.authority) throw new IllegalArgumentException("tradeAuthority");
            if (!q.open() || q.version != version) throw new IllegalArgumentException("staleQuote");
            State state = q.state;
            boolean sold = q.sold, bought = q.bought;
            UUID settlement = null;
            switch (op) {
                case END -> state = State.CLOSED;
                case ACCEPT, COUNTER -> {
                    if (op == Reply.ACCEPT && q.state != State.OFFERED || player.equals(q.proposer)) throw new IllegalArgumentException("staleQuote");
                    if (op == Reply.COUNTER) {
                        if (!valid(units, price)) throw new IllegalArgumentException("Order terms");
                        return record(tx, player, new Quote(id, q.seller, q.buyer, q.good, units, price, player,
                                Math.incrementExact(version), State.OFFERED, false, false, null));
                    }
                    state = State.AGREED;
                }
                case SIGN -> {
                    if (q.state != State.AGREED || q.signed(player)) throw new IllegalArgumentException("staleQuote");
                    // A failed final check leaves the first signature intact. Only a fresh second request can retry.
                    if (!checks.ready()) throw new IllegalArgumentException("unmet");
                    sold |= seller;
                    bought |= !seller;
                    if (sold && bought) {
                        settlement = production.deliver(tx, s, b, q.units, q.total());
                        store.save(s);
                        store.save(b);
                        state = State.FILLED;
                    }
                }
            }
            return record(tx, player, new Quote(id, q.seller, q.buyer, q.good, q.units, q.price, q.proposer,
                    version, state, sold, bought, settlement));
        }, id, version, op, units, price);
    }

    private String record(Execution tx, UUID player, Quote q) {
        store.save(q);
        tx.recordIntent("p17/quote/" + tx.sequence(), player + "/" + q.id + "/" + q.version + "/" + q.state
                + "/" + q.units + "/" + q.price + "/" + q.settlement);
        return Long.toString(q.id);
    }
}

package com.bbmurloc.victoriaeconomics.prototype;

import com.bbmurloc.victoriaeconomics.accounting.Accounting;
import com.bbmurloc.victoriaeconomics.prototype.PrototypeRepository.*;
import com.bbmurloc.victoriaeconomics.time.EconomicScheduler.Execution;
import java.util.List;
import java.util.UUID;

import static com.bbmurloc.victoriaeconomics.prototype.Scenario.*;
import static java.lang.Math.*;

/** The remaining quantity of an open ask IS its reservation. Bid holds use server-generated M1 keys. */
public final class Exchange {
    public enum Command { LIST, APPROVE, GIVE, BID, ASK, CANCEL }
    private final PrototypeRepository store;
    private final Accounting funds;

    Exchange(PrototypeRepository store, Accounting funds) {
        this.store = store;
        this.funds = funds;
    }

    void execute(Execution tx, Company firm, UUID owner, Command action, long quantity, long price, UUID target) {
        UUID id = firm.actor;
        var book = store.book(id);
        switch (action) {
            case LIST -> {
                require(!firm.listed, "Already public");
                firm.listed = true;
                store.save(firm);
            }
            case APPROVE -> {
                require(firm.plan.offering() && holding(id, owner).units() > 0, "No vote");
                store.approve(id, firm.round, owner);
            }
            case GIVE -> {
                require(!owner.equals(target) && quantity > 0 && quantity <= free(id, owner, book), "Check free shares");
                transfer(tx, id, owner, target, quantity, null);
            }
            case CANCEL -> {
                var order = book.stream().filter(o -> o.owner().equals(owner) && o.id() == quantity).findFirst()
                        .orElseThrow(() -> new IllegalArgumentException("Not your open order"));
                if (order.bid()) funds.releaseTrade(tx, owner, order.hold(), multiplyExact(order.price(), order.remaining()));
                store.reduce(order, order.remaining());
            }
            case BID, ASK -> {
                require(firm.listed && quantity > 0 && quantity <= ORDER_LIMIT && price > 0 && price <= MAX_QUOTE,
                        "Check listing, quantity and price");
                boolean bid = action == Command.BID;
                var taker = new Order(tx.sequence(), id, owner, bid, price, quantity, UUID.randomUUID());
                if (bid) funds.reserveTrade(tx, owner, taker.hold(), multiplyExact(price, quantity));
                else require(quantity <= free(id, owner, book), "Not enough free shares");
                store.place(taker, tx.at().tick());
                long left = quantity;
                for (Order maker : book) {
                    if (maker.bid() == bid) continue;
                    if (bid ? maker.price() > price : maker.price() < price) break;
                    require(!owner.equals(maker.owner()), "Self trade");
                    long units = min(maker.remaining(), left);
                    settle(tx, bid ? taker : maker, bid ? maker : taker, units, maker.price());
                    left -= units;
                    if (left == 0) break;
                }
                require(store.book(id).size() <= BOOK_LIMIT, "Book full");
            }
        }
    }

    private void settle(Execution tx, Order bid, Order ask, long units, long price) {
        long paid = multiplyExact(price, units);
        funds.consumeTrade(tx, bid.owner(), ask.owner(), bid.hold(), paid);
        long saving = multiplyExact(bid.price() - price, units);
        if (saving > 0) funds.releaseTrade(tx, bid.owner(), bid.hold(), saving);
        transfer(tx, bid.firm(), ask.owner(), bid.owner(), units, paid);
        store.reduce(bid, units);
        store.reduce(ask, units);
        Fill fill = new Fill(bid.firm(), bid.owner(), ask.owner(), units, price, bid.id(), ask.id(), tx.at().tick());
        store.fill(fill);
        tx.recordIntent("p06/fill/" + bid.id() + "/" + ask.id(), fill.toString());
    }

    private long free(UUID firm, UUID owner, List<Order> book) {
        long held = book.stream().filter(o -> !o.bid() && o.owner().equals(owner)).mapToLong(Order::remaining).sum();
        return holding(firm, owner).units() - held;
    }

    private Share holding(UUID firm, UUID owner) {
        return store.shares(firm).stream().filter(p -> p.owner().equals(owner)).findFirst()
                .orElse(new Share(owner, 0, 0, 0));
    }

    private void transfer(Execution tx, UUID firm, UUID from, UUID to, long units, Long proceeds) {
        Share seller = holding(firm, from), buyer = holding(firm, to);
        require(units <= seller.units(), "Insufficient shares");
        long cost = multiplyExact(seller.basis(), units) / seller.units();
        long gain = proceeds == null ? 0 : proceeds - cost;
        store.position(tx, firm, new Share(from, seller.units() - units, seller.capital(), seller.dividends(),
                seller.basis() - cost, addExact(seller.realized(), gain)));
        store.position(tx, firm, new Share(to, addExact(buyer.units(), units), buyer.capital(), buyer.dividends(),
                addExact(buyer.basis(), proceeds == null ? cost : proceeds), buyer.realized()));
    }

    private static void require(boolean condition, String reason) {
        if (!condition) throw new IllegalArgumentException(reason);
    }
}

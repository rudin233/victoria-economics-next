package com.bbmurloc.victoriaeconomics.settlement;

import com.bbmurloc.victoriaeconomics.accounting.Accounting;
import com.bbmurloc.victoriaeconomics.accounting.Money;
import com.bbmurloc.victoriaeconomics.actor.ActorService;
import com.bbmurloc.victoriaeconomics.actor.ActorService.Permission;
import com.bbmurloc.victoriaeconomics.goods.GoodsCatalog;
import com.bbmurloc.victoriaeconomics.inventory.Inventory;
import com.bbmurloc.victoriaeconomics.inventory.Inventory.Key;
import com.bbmurloc.victoriaeconomics.time.EconomicScheduler.Execution;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public final class Settlement {
    public enum Status { OPEN, SETTLED, CANCELLED, DECLINED, INVALIDATED }
    public record Offer(UUID id, UUID seller, UUID sellerExecutor, UUID buyer, UUID depot, String good,
                        long quantity, Money price, Status status) {
        public Key stock() { return new Key(seller, depot, good); }
    }
    public record OfferPageRow(long cursor, Offer offer) {}
    public interface Repository {
        Optional<Offer> find(UUID id);
        List<OfferPageRow> list(UUID actor, int limit, long afterCursor);
        void add(Execution tx, Offer offer);
        void transition(Execution tx, Offer offer, Status next, String executor);
        void record(Execution tx, Offer offer, UUID buyerExecutor, UUID settlement);
        UUID settledId(UUID offer);
    }
    private final ActorService actors;
    private final Accounting funds;
    private final Inventory stock;
    private final GoodsCatalog goods;
    private final Repository store;

    public Settlement(ActorService actors, Accounting funds, Inventory stock, GoodsCatalog goods, Repository store) {
        this.actors = actors;
        this.funds = funds;
        this.stock = stock;
        this.goods = goods;
        this.store = store;
    }

    public Offer offer(Execution tx, UUID player, UUID seller, UUID buyer, String good, long quantity, Money price, UUID request) {
        actors.authorize(player, seller, Permission.TRADE_OFFER);
        actors.requireActive(buyer);
        funds.account(seller);
        funds.account(buyer);
        if (seller.equals(buyer) || quantity <= 0 || !goods.require(good).tradable()) {
            throw new IllegalArgumentException("Invalid trade terms");
        }
        UUID location = stock.depot().id();
        String id = ActorService.playerRequest(player, request).apply(tx, "settlement/offer", () -> {
            var offer = new Offer(UUID.randomUUID(), seller, player, buyer, location, good, quantity, price, Status.OPEN);
            stock.reserve(tx, offer.stock(), Inventory.Purpose.TRADE, offer.id(), quantity);
            store.add(tx, offer);
            return offer.id().toString();
        }, seller, buyer, location, good, quantity, price.minor());
        return required(UUID.fromString(id));
    }

    public UUID accept(Execution tx, UUID player, UUID buyer, UUID offerId, UUID request) {
        Offer offer = required(offerId);
        requireSide(buyer, offer.buyer());
        actors.authorize(player, buyer, Permission.TRADE_ACCEPT);
        String result = ActorService.playerRequest(player, request).apply(tx, "settlement/accept", () -> {
            if (offer.status() == Status.SETTLED) return store.settledId(offerId).toString();
            requireOpen(offer);
            actors.authorize(offer.sellerExecutor(), offer.seller(), Permission.TRADE_OFFER);
            if (!goods.require(offer.good()).tradable() || !stock.depot().id().equals(offer.depot())
                    || stock.remaining(offer.stock(), Inventory.Purpose.TRADE, offer.id()) != offer.quantity()) {
                throw new IllegalStateException("Trade terms and reserved inventory disagree");
            }
            funds.reserveTrade(tx, buyer, offerId, offer.price().minor());
            funds.consumeTrade(tx, buyer, offer.seller(), offerId, offer.price().minor());
            stock.transferTrade(tx, offer.stock(), buyer, offerId, offer.quantity());
            UUID id = UUID.randomUUID();
            store.record(tx, offer, player, id);
            store.transition(tx, offer, Status.SETTLED, player.toString());
            tx.recordIntent("trade-settled/" + id, "TradeSettled/v1/" + id + "/" + offerId);
            return id.toString();
        }, buyer, offerId);
        return UUID.fromString(result);
    }

    public Offer close(Execution tx, UUID player, UUID actor, UUID offerId, boolean decline, UUID request) {
        Offer offer = required(offerId);
        requireSide(actor, decline ? offer.buyer() : offer.seller());
        actors.authorize(player, actor, Permission.TRADE_CANCEL);
        Status next = decline ? Status.DECLINED : Status.CANCELLED;
        ActorService.playerRequest(player, request).apply(tx, "settlement/close", () -> {
            release(tx, offer, next, player.toString());
            return next.name();
        }, actor, offerId, next);
        return required(offerId);
    }

    /** Trusted recovery can release an ineligible offer, never settle it on a participant's behalf. */
    public void invalidate(Execution tx, UUID offerId) {
        Offer offer = required(offerId);
        requireOpen(offer);
        try {
            actors.authorize(offer.sellerExecutor(), offer.seller(), Permission.TRADE_OFFER);
            actors.requireActive(offer.buyer());
        } catch (IllegalArgumentException ineligible) {
            release(tx, offer, Status.INVALIDATED, "system/trade-recovery");
            return;
        }
        throw new IllegalArgumentException("Offer still has valid participants and authority");
    }

    public List<OfferPageRow> offers(UUID player, UUID actor, int limit, long afterCursor) {
        actors.authorize(player, actor, Permission.TRADE_CANCEL);
        if (limit < 1 || limit > 50 || afterCursor < 0) throw new IllegalArgumentException("Invalid page");
        return store.list(actor, limit, afterCursor);
    }

    private void release(Execution tx, Offer offer, Status next, String executor) {
        requireOpen(offer);
        if (stock.remaining(offer.stock(), Inventory.Purpose.TRADE, offer.id()) != offer.quantity()) {
            throw new IllegalStateException("Missing or incorrect trade reservation");
        }
        stock.release(tx, offer.stock(), Inventory.Purpose.TRADE, offer.id(), offer.quantity());
        store.transition(tx, offer, next, executor);
    }

    private Offer required(UUID id) {
        return store.find(id).orElseThrow(() -> new IllegalArgumentException("Unknown trade offer"));
    }

    private static void requireOpen(Offer offer) {
        if (offer.status() != Status.OPEN) throw new IllegalArgumentException("Trade offer is closed");
    }

    private static void requireSide(UUID actual, UUID expected) {
        if (!expected.equals(actual)) throw new IllegalArgumentException("Actor is not this participant");
    }
}

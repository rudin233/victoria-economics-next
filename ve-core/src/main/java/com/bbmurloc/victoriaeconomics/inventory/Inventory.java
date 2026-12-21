package com.bbmurloc.victoriaeconomics.inventory;

import com.bbmurloc.victoriaeconomics.actor.ActorService;
import com.bbmurloc.victoriaeconomics.actor.ActorService.Kind;
import com.bbmurloc.victoriaeconomics.actor.ActorService.Permission;
import com.bbmurloc.victoriaeconomics.goods.GoodsCatalog;
import com.bbmurloc.victoriaeconomics.time.EconomicScheduler.Execution;
import java.util.Optional;
import java.util.UUID;

public final class Inventory {
    public static final String DEPOT = "M1_DEPOT";
    public enum Purpose { TRADE, WITHDRAWAL }
    public record Depot(UUID id, UUID custodian) {}
    public record Key(UUID owner, UUID location, String good) {}
    public record Position(Key key, long total, long reserved) {
        public Position {
            if (reserved < 0 || total < reserved) throw new IllegalArgumentException("Invalid stock quantities");
        }
        public long available() { return total - reserved; }
    }
    public record Hold(UUID operation, Purpose purpose, Key source, long original, long remaining) {}
    public record Claim(UUID operation, Key target, long quantity) {}
    public interface Repository {
        Optional<Depot> depot();
        void depot(Depot depot);
        Position position(Key key);
        void change(Execution tx, Position before, Position after, String kind, UUID operation);
        Optional<Hold> hold(UUID operation, Purpose purpose);
        void hold(Hold hold);
        void remaining(Hold hold, long remaining);
        long total(String good);
        long claimed(String good, Key target);
        Optional<Claim> claim(UUID operation);
        void claim(Claim claim);
        void removeClaim(UUID operation);
        boolean reconciled();
    }
    private final ActorService actors;
    private final GoodsCatalog goods;
    private final Repository store;

    public Inventory(ActorService actors, GoodsCatalog goods, Repository store) {
        this.actors = actors;
        this.goods = goods;
        this.store = store;
    }

    public Depot initialize(UUID custodian) {
        if (actors.requireActive(custodian).kind() != Kind.PUBLIC_INSTITUTION) {
            throw new IllegalArgumentException("The public depot requires a public custodian");
        }
        return store.depot().map(existing -> {
            if (!existing.custodian().equals(custodian)) throw new IllegalArgumentException("Depot custodian conflicts");
            return existing;
        }).orElseGet(() -> {
            var depot = new Depot(UUID.randomUUID(), custodian);
            store.depot(depot);
            return depot;
        });
    }

    public Depot depot() {
        return store.depot().orElseThrow(() -> new IllegalStateException("Public depot is unavailable"));
    }

    public Position query(UUID player, Key key) {
        actors.authorize(player, key.owner(), Permission.STOCK_QUERY);
        return position(key);
    }

    public Position position(Key key) {
        if (!depot().id().equals(key.location()) || !goods.require(key.good()).storable()) {
            throw new IllegalArgumentException("Unsupported depot or good");
        }
        actors.byId(key.owner());
        return store.position(key);
    }

    public void reserve(Execution tx, Key key, Purpose purpose, UUID operation, long amount) {
        positive(amount);
        actors.requireActive(key.owner());
        var before = position(key);
        if (before.available() < amount || store.hold(operation, purpose).isPresent()) {
            throw new IllegalArgumentException("Insufficient stock or duplicate reservation");
        }
        store.hold(new Hold(operation, purpose, key, amount, amount));
        change(tx, before, before.total(), Math.addExact(before.reserved(), amount), "RESERVE", operation);
    }

    public void release(Execution tx, Key key, Purpose purpose, UUID operation, long amount) {
        Hold hold = requireHold(key, purpose, operation, amount);
        Position before = position(key);
        change(tx, before, before.total(), before.reserved() - amount, "RELEASE", operation);
        store.remaining(hold, hold.remaining() - amount);
    }

    public void transferTrade(Execution tx, Key source, UUID buyer, UUID trade, long amount) {
        if (source.owner().equals(buyer) || !goods.require(source.good()).tradable()) {
            throw new IllegalArgumentException("Ineligible trade stock");
        }
        actors.requireActive(source.owner());
        actors.requireActive(buyer);
        Hold hold = requireHold(source, Purpose.TRADE, trade, amount);
        Position from = position(source);
        Position to = position(new Key(buyer, source.location(), source.good()));
        long received = Math.addExact(to.total(), amount);
        Math.addExact(received, store.claimed(source.good(), to.key()));
        change(tx, from, from.total() - amount, from.reserved() - amount, "TRADE_OUT", trade);
        change(tx, to, received, to.reserved(), "TRADE_IN", trade);
        store.remaining(hold, hold.remaining() - amount);
    }

    public long remaining(Key key, Purpose purpose, UUID operation) {
        var hold = store.hold(operation, purpose).orElseThrow(() -> new IllegalArgumentException("Unknown stock reservation"));
        if (!hold.source().equals(key)) throw new IllegalArgumentException("Reservation belongs to another position");
        return hold.remaining();
    }

    /** Trusted batch and final-use postings. Caller owns the batch/consumption receipt in this transaction. */
    public void produce(Execution tx, Key key, long quantity, UUID batch) {
        positive(quantity);
        if (actors.requireActive(key.owner()).kind() != Kind.ENTERPRISE) throw new IllegalArgumentException("Invalid producer");
        var before = position(key);
        long total = Math.addExact(before.total(), quantity);
        Math.addExact(total, store.claimed(key.good(), key));
        Math.addExact(Math.addExact(store.total(key.good()), store.claimed(key.good(), null)), quantity);
        change(tx, before, total, before.reserved(), "PRODUCTION", batch);
    }

    public void consume(Execution tx, Key key, long quantity, UUID basis) {
        positive(quantity);
        var kind = actors.requireActive(key.owner()).kind();
        var before = position(key);
        if ((kind != Kind.ENTERPRISE && kind != Kind.POPULATION) || before.available() < quantity) {
            throw new IllegalArgumentException("Invalid consumption or unavailable stock");
        }
        change(tx, before, before.total() - quantity, before.reserved(),
                kind == Kind.ENTERPRISE ? "MATERIAL" : "CONSUMPTION", basis);
    }

    public boolean reconciled() { return store.reconciled(); }

    /** Reserves space for a deposit or for reversal of an undelivered withdrawal. A claim is not an asset. */
    public void claimDeposit(Key target, UUID operation, long quantity) {
        positive(quantity);
        actors.requireActive(target.owner());
        var before = position(target);
        Math.addExact(Math.addExact(before.total(), store.claimed(target.good(), target)), quantity);
        Math.addExact(Math.addExact(store.total(target.good()), store.claimed(target.good(), null)), quantity);
        store.claim(new Claim(operation, target, quantity));
    }

    public void cancelDeposit(Key target, UUID operation, long quantity) {
        requireClaim(target, operation, quantity);
        store.removeClaim(operation);
    }

    /** Trusted protocol calls only after verification of the immutable plan's durable world evidence. */
    public void finalizeDeposit(Execution tx, Key target, UUID operation, long quantity) {
        consumeInboundClaim(tx, target, operation, quantity, "ITEM_DEPOSIT");
    }

    /** Restores withdrawn stock only when the world adapter knows the delivery did not modify inventory. */
    public void restoreUndeliveredWithdrawal(Execution tx, Key target, UUID operation, long quantity) {
        consumeInboundClaim(tx, target, operation, quantity, "ITEM_WITHDRAWAL_RETURN");
    }

    private void consumeInboundClaim(Execution tx, Key target, UUID operation, long quantity, String movement) {
        requireClaim(target, operation, quantity);
        var before = position(target);
        store.removeClaim(operation);
        change(tx, before, Math.addExact(before.total(), quantity), before.reserved(), movement, operation);
    }

    /** Trusted isolated sale only. The prepared quote holds the space until this same transaction closes it. */
    public void receiveOre(Execution tx, Key target, UUID operation, long quantity) {
        positive(quantity);
        if (actors.requireActive(target.owner()).kind()!=Kind.ENTERPRISE || quantity>64 ||
                !("ve:raw_iron".equals(target.good()) || "ve:coal".equals(target.good())))
            throw new IllegalArgumentException("Invalid ore delivery");
        var before=position(target);
        change(tx,before,Math.addExact(before.total(),quantity),before.reserved(),"ORE_RECEIPT",operation);
    }

    public void finalizeWithdrawal(Execution tx, Key source, UUID operation, long quantity) {
        Hold hold = requireHold(source, Purpose.WITHDRAWAL, operation, quantity);
        var before = position(source);
        if (hold.remaining() != quantity) throw new IllegalStateException("Withdrawal hold changed");
        change(tx, before, before.total() - quantity, before.reserved() - quantity, "ITEM_WITHDRAW", operation);
        store.remaining(hold, 0);
    }

    private void requireClaim(Key target, UUID operation, long quantity) {
        if (!store.claim(operation).equals(Optional.of(new Claim(operation, target, quantity)))) {
            throw new IllegalStateException("Inbound capacity claim does not match the operation");
        }
    }

    private Hold requireHold(Key key, Purpose purpose, UUID operation, long quantity) {
        positive(quantity);
        var hold = store.hold(operation, purpose).orElseThrow(() -> new IllegalArgumentException("Unknown stock reservation"));
        if (!hold.source().equals(key) || hold.remaining() < quantity) {
            throw new IllegalArgumentException("Stock reservation does not match the operation");
        }
        return hold;
    }

    private void change(Execution tx, Position before, long total, long reserved, String kind, UUID operation) {
        store.change(tx, before, new Position(before.key(), total, reserved), kind, operation);
    }

    private static void positive(long amount) {
        if (amount <= 0) throw new IllegalArgumentException("Stock amount must be positive");
    }
}

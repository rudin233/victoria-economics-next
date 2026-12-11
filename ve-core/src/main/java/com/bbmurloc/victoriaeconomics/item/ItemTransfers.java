package com.bbmurloc.victoriaeconomics.item;

import com.bbmurloc.victoriaeconomics.actor.ActorService;
import com.bbmurloc.victoriaeconomics.actor.ActorService.Kind;
import com.bbmurloc.victoriaeconomics.actor.ActorService.Permission;
import com.bbmurloc.victoriaeconomics.goods.GoodsCatalog;
import com.bbmurloc.victoriaeconomics.inventory.Inventory;
import com.bbmurloc.victoriaeconomics.time.EconomicScheduler.Execution;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Transactional authority for item operations. Only trusted server adapters report world outcomes. */
public final class ItemTransfers {
    private static final String PRACTICAL = "practical-v1/";
    public enum Direction { DEPOSIT, WITHDRAW }
    public enum State { PREPARED, WORLD_AUTHORIZED, WORLD_DURABLE, FINALIZED, ABORTED, QUARANTINED, CLOSED }
    public enum Evidence { APPLIED, FENCED_NOT_APPLIED, UNKNOWN, RELEASED }
    public record Plan(UUID ledger, UUID player, Inventory.Key key, Direction direction, int slot, int quantity,
                       String before, String after, String catalog, String hash) {
        public Plan {
            Objects.requireNonNull(ledger);
            Objects.requireNonNull(player);
            Objects.requireNonNull(key);
            Objects.requireNonNull(direction);
            if (slot < 0 || slot >= 36 || quantity <= 0 || before == null || after == null || before.equals(after)
                    || !sha256(catalog) || !sha256(hash)) {
                throw new IllegalArgumentException("Invalid trusted slot plan");
            }
        }
        private static boolean sha256(String s) { return s != null && s.matches("[0-9a-f]{64}"); }
    }
    public record Proof(UUID ledger, UUID player, UUID operation, String planHash, String slotFingerprint,
                        String durableVersion, Evidence kind, State releasedOutcome) {}
    public record Operation(UUID id, Plan plan, State state, State outcome, String version) {}
    public record Slot(String item, int count, boolean standard, int requestedItemMax) {}
    public record Request(UUID player, UUID owner, UUID id, Direction direction, String good, int slot, int quantity) {
        public Request {
            Objects.requireNonNull(player);
            Objects.requireNonNull(owner);
            Objects.requireNonNull(id);
            Objects.requireNonNull(direction);
            Objects.requireNonNull(good);
            if (slot < 0 || slot >= 36 || quantity < 1) throw new IllegalArgumentException("Invalid main-inventory slot or quantity");
        }
    }
    public record Start(Operation operation, boolean fresh) {}
    public enum Delivery {
        SAVED, NO_CHANGE, SAVE_UNCONFIRMED, WORLD_ERROR
    }
    public interface Repository {
        Optional<Operation> find(UUID id);
        boolean inFlight(UUID player);
        void create(Execution tx, Operation operation);
        void transition(Execution tx, Operation before, Operation after);
    }

    private final UUID ledger;
    private final ActorService actors;
    private final Inventory stock;
    private final GoodsCatalog goods;
    private final Repository store;

    public ItemTransfers(UUID ledger, ActorService actors, Inventory stock, GoodsCatalog goods, Repository store) {
        this.ledger = ledger;
        this.actors = actors;
        this.stock = stock;
        this.goods = goods;
        this.store = store;
    }

    public Start beginPractical(Execution tx, Request request, Slot before) {
        requirePersonal(request.player(), request.owner());
        boolean[] fresh = {false};
        String id = ActorService.playerRequest(request.player(), request.id()).apply(tx, "item/practical", () -> {
            if (store.inFlight(request.player())) throw new IllegalArgumentException("Player already has an incomplete conversion");
            Plan plan = practicalPlan(request, before);
            UUID operation = UUID.randomUUID();
            var prepared = new Operation(operation, plan, State.PREPARED, null, PRACTICAL + "PREPARED");
            store.create(tx, prepared);
            if (plan.direction() == Direction.WITHDRAW) {
                stock.reserve(tx, plan.key(), Inventory.Purpose.WITHDRAWAL, operation, plan.quantity());
                stock.finalizeWithdrawal(tx, plan.key(), operation, plan.quantity());
            }
            // A withdrawal uses the vacated capacity only for a proven no-change reversal.
            stock.claimDeposit(plan.key(), operation, plan.quantity());
            move(tx, prepared, State.WORLD_AUTHORIZED, null, PRACTICAL
                    + (plan.direction() == Direction.WITHDRAW ? "DEBITED_AWAITING_WORLD" : "AWAITING_WORLD"));
            fresh[0] = true;
            return operation.toString();
        }, request.owner(), request.direction(), request.good(), request.slot(), request.quantity());
        return new Start(required(UUID.fromString(id)), fresh[0]);
    }

    public Operation finishPractical(Execution tx, UUID id, Delivery delivery) {
        Objects.requireNonNull(delivery);
        var op = required(id);
        if (!practical(op)) throw new IllegalArgumentException("Expected a practical conversion");
        if (op.state() == State.CLOSED || op.state() == State.QUARANTINED) return op;
        requireState(op, State.WORLD_AUTHORIZED);
        Plan plan = op.plan();
        if (delivery == Delivery.SAVED) {
            if (plan.direction() == Direction.DEPOSIT) {
                stock.finalizeDeposit(tx, plan.key(), id, plan.quantity());
            } else {
                stock.cancelDeposit(plan.key(), id, plan.quantity());
            }
            return move(tx, op, State.CLOSED, State.FINALIZED, PRACTICAL + delivery);
        }
        if (delivery == Delivery.NO_CHANGE) {
            if (plan.direction() == Direction.DEPOSIT) {
                stock.cancelDeposit(plan.key(), id, plan.quantity());
            } else {
                stock.restoreUndeliveredWithdrawal(tx, plan.key(), id, plan.quantity());
            }
            return move(tx, op, State.CLOSED, State.ABORTED, PRACTICAL + delivery);
        }
        return move(tx, op, State.QUARANTINED, null, PRACTICAL + delivery);
    }

    private Plan practicalPlan(Request request, Slot slot) {
        var good = goods.require(request.good());
        if (!good.convertible() || slot.requestedItemMax() < request.quantity()) {
            throw new IllegalArgumentException("Unsupported good or quantity exceeds the stack limit");
        }
        int afterCount;
        if (request.direction() == Direction.DEPOSIT) {
            if (!slot.standard() || !good.item().equals(slot.item()) || slot.count() < request.quantity()
                    || slot.count() > slot.requestedItemMax()) {
                throw new IllegalArgumentException("Selected slot lacks enough standard items of this good");
            }
            afterCount = slot.count() - request.quantity();
        } else {
            if (slot.count() != 0) throw new IllegalArgumentException("Withdrawal requires an empty main-inventory slot");
            afterCount = request.quantity();
        }
        String before = slotFingerprint(good.item(), slot.count());
        String after = slotFingerprint(good.item(), afterCount);
        var key = new Inventory.Key(request.owner(), stock.depot().id(), good.id());
        String catalog = goods.fingerprint();
        String binding = ledger + "|" + key + "|" + request + "|" + before + "|" + after + "|" + catalog;
        return new Plan(ledger, request.player(), key, request.direction(), request.slot(), request.quantity(),
                before, after, catalog, hash(binding));
    }

    public static String slotFingerprint(String item, int count) {
        return count == 0 ? "empty" : item + "/" + count;
    }

    private static String hash(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException(failure);
        }
    }

    public Operation prepare(Execution tx, Plan plan, UUID request) {
        checkPlan(plan);
        String id = ActorService.playerRequest(plan.player(), request).apply(tx, "item/prepare", () -> {
            requirePersonal(plan);
            if (store.inFlight(plan.player())) throw new IllegalArgumentException("Player already has an incomplete conversion");
            UUID operation = UUID.randomUUID();
            store.create(tx, new Operation(operation, plan, State.PREPARED, null, null));
            switch (plan.direction()) {
                case DEPOSIT -> stock.claimDeposit(plan.key(), operation, plan.quantity());
                case WITHDRAW -> stock.reserve(tx, plan.key(), Inventory.Purpose.WITHDRAWAL, operation, plan.quantity());
            }
            return operation.toString();
        }, plan.ledger(), plan.key(), plan.direction(), plan.slot(), plan.quantity(), plan.before(), plan.after(), plan.catalog(), plan.hash());
        return required(UUID.fromString(id));
    }

    public Operation authorizeWorld(Execution tx, UUID id) {
        var op = legacy(id);
        if (op.state() == State.WORLD_AUTHORIZED) return op;
        requireState(op, State.PREPARED);
        requirePersonal(op.plan());
        checkPlan(op.plan());
        return move(tx, op, State.WORLD_AUTHORIZED, null, null);
    }

    public Operation observe(Execution tx, Proof proof) {
        Operation op = legacy(proof.operation());
        Plan p = op.plan();
        if (proof.kind() == Evidence.RELEASED) {
            if (op.state() == State.CLOSED && validIdentity(p, proof) && op.outcome() == proof.releasedOutcome()
                    && Objects.equals(op.version(), proof.durableVersion())) {
                return op;
            }
            if (op.state() != State.FINALIZED && op.state() != State.ABORTED || !validIdentity(p, proof)
                    || op.outcome() != proof.releasedOutcome()) {
                throw new IllegalArgumentException("Invalid durable release evidence");
            }
            return move(tx, op, State.CLOSED, op.outcome(), proof.durableVersion());
        }
        if (op.state() == State.FINALIZED && proof.kind() == Evidence.APPLIED && validIdentity(p, proof)
                && p.after().equals(proof.slotFingerprint()) && Objects.equals(op.version(), proof.durableVersion())) {
            return op;
        }
        if (op.state() != State.WORLD_AUTHORIZED && op.state() != State.WORLD_DURABLE && op.state() != State.QUARANTINED) {
            throw new IllegalArgumentException("Operation cannot receive world evidence");
        }
        if (validIdentity(p, proof)) {
            if (proof.kind() == Evidence.APPLIED && p.after().equals(proof.slotFingerprint())) {
                if (op.version() == null || op.version().equals(proof.durableVersion())) {
                    return move(tx, op, State.WORLD_DURABLE, null, proof.durableVersion());
                }
            }
            if (proof.kind() == Evidence.FENCED_NOT_APPLIED && p.before().equals(proof.slotFingerprint()) && op.version() == null) {
                return abort(tx, op);
            }
        }
        return move(tx, op, State.QUARANTINED, null, op.version());
    }

    public Operation finalizeStock(Execution tx, UUID id) {
        Operation op = legacy(id);
        if (op.state() == State.FINALIZED || op.state() == State.CLOSED && op.outcome() == State.FINALIZED) return op;
        requireState(op, State.WORLD_DURABLE);
        Plan p = op.plan();
        switch (p.direction()) {
            case DEPOSIT -> stock.finalizeDeposit(tx, p.key(), id, p.quantity());
            case WITHDRAW -> stock.finalizeWithdrawal(tx, p.key(), id, p.quantity());
        }
        return move(tx, op, State.FINALIZED, State.FINALIZED, op.version());
    }

    public Operation cancelPrepared(Execution tx, UUID id, UUID player) {
        Operation op = legacy(id);
        if (!op.plan().player().equals(player)) throw new IllegalArgumentException("Operation is not owned by player");
        if (op.outcome() == State.ABORTED) return op;
        requireState(op, State.PREPARED);
        return abort(tx, op);
    }

    private Operation abort(Execution tx, Operation op) {
        Plan p = op.plan();
        switch (p.direction()) {
            case DEPOSIT -> stock.cancelDeposit(p.key(), op.id(), p.quantity());
            case WITHDRAW -> stock.release(tx, p.key(), Inventory.Purpose.WITHDRAWAL, op.id(), p.quantity());
        }
        return move(tx, op, State.ABORTED, State.ABORTED, null);
    }

    private Operation move(Execution tx, Operation op, State state, State outcome, String version) {
        if (op.state() == state && Objects.equals(op.version(), version)) return op;
        var next = new Operation(op.id(), op.plan(), state, outcome, version);
        store.transition(tx, op, next);
        return next;
    }

    private Operation required(UUID id) {
        return store.find(id).orElseThrow(() -> new IllegalArgumentException("Unknown item conversion"));
    }

    private Operation legacy(UUID id) {
        var op = required(id);
        if (practical(op)) throw new IllegalArgumentException("Practical conversions do not accept legacy evidence");
        return op;
    }

    private static boolean practical(Operation op) {
        return op.version() != null && op.version().startsWith(PRACTICAL);
    }

    private void requirePersonal(Plan p) {
        requirePersonal(p.player(), p.key().owner());
    }

    private void requirePersonal(UUID player, UUID owner) {
        if (actors.authorize(player, owner, Permission.ACCOUNT_OPEN).kind() != Kind.PERSONAL) {
            throw new IllegalArgumentException("Only the personal owner may convert items");
        }
    }

    private void checkPlan(Plan p) {
        if (!ledger.equals(p.ledger()) || !goods.fingerprint().equals(p.catalog()) || !goods.require(p.key().good()).convertible()) {
            throw new IllegalArgumentException("Wrong ledger, catalog or goods");
        }
    }

    private static boolean validIdentity(Plan p, Proof proof) {
        return p.ledger().equals(proof.ledger()) && p.player().equals(proof.player()) && p.hash().equals(proof.planHash())
                && proof.durableVersion() != null && !proof.durableVersion().isBlank()
                && !proof.durableVersion().startsWith(PRACTICAL);
    }

    private static void requireState(Operation op, State state) {
        if (op.state() != state) throw new IllegalArgumentException("Expected conversion state " + state);
    }
}

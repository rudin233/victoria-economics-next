package com.bbmurloc.victoriaeconomics.actor;

import com.bbmurloc.victoriaeconomics.time.EconomicScheduler.Execution;
import com.bbmurloc.victoriaeconomics.transaction.EconomicRequest;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Identity and current authorization. Every write runs in the caller's economic transaction. */
public final class ActorService {
    public enum Kind { PERSONAL, ENTERPRISE, POPULATION, PUBLIC_INSTITUTION }
    public enum Status { ACTIVE, RESTRICTED, TERMINATED }
    public enum Permission { ACCOUNT_OPEN, ACCOUNT_TRANSFER, ACCOUNT_QUERY, STOCK_QUERY, TRADE_OFFER, TRADE_ACCEPT, TRADE_CANCEL,
        MANAGE_PRODUCTION, ISSUE_SHARES, DISTRIBUTE_PROFIT }
    public enum SystemUse { REGISTRATION, AUTHORITY_ADMINISTRATION, RESTRICTION }
    public record Actor(UUID id, Kind kind, Status status, String source) {}
    public record Grant(UUID id, UUID actor, UUID player, Permission permission, boolean revoked) {}

    public interface Repository {
        Optional<Actor> find(UUID id);
        Optional<Actor> find(Kind kind, String source);
        void insert(Actor actor, Execution execution);
        void status(UUID id, Status status);
        Optional<Grant> grant(UUID id);
        boolean authorized(UUID actor, UUID player, Permission permission);
        void grant(Grant grant, Execution execution);
        void revoke(UUID id, Execution execution);
        void audit(Execution execution, UUID actor, String action, String principal, String basis);
    }

    private final Repository repository;

    public ActorService(Repository repository) {
        this.repository = Objects.requireNonNull(repository);
    }

    public static EconomicRequest playerRequest(UUID player, UUID request) {
        return new EconomicRequest("player/" + Objects.requireNonNull(player), request);
    }

    public Actor personal(Execution tx, UUID player, UUID request) {
        return byId(UUID.fromString(playerRequest(player, request).apply(tx, "actor/personal",
                () -> ensure(tx, Kind.PERSONAL, player.toString(), "player/" + player, "authenticated-entry").toString(), player)));
    }

    public Actor register(Execution tx, SystemUse use, Kind kind, String source, String basis, UUID request) {
        requireUse(use, SystemUse.REGISTRATION, basis);
        if (kind == Kind.PERSONAL || source == null || !source.matches("[a-zA-Z0-9_:/.-]{1,120}")) {
            throw new IllegalArgumentException("Invalid non-personal registration");
        }
        return byId(UUID.fromString(system(use, request).apply(tx, "actor/register",
                () -> ensure(tx, kind, source, system(use, request).principal(), basis).toString(), kind, source, basis)));
    }

    private UUID ensure(Execution tx, Kind kind, String source, String principal, String basis) {
        return repository.find(kind, source).map(Actor::id).orElseGet(() -> {
            Actor actor = new Actor(UUID.randomUUID(), kind, Status.ACTIVE, source);
            repository.insert(actor, tx);
            repository.audit(tx, actor.id(), "REGISTER", principal, basis);
            return actor.id();
        });
    }

    public UUID grant(Execution tx, SystemUse use, UUID actor, UUID player, Permission permission, String basis, UUID request) {
        requireUse(use, SystemUse.AUTHORITY_ADMINISTRATION, basis);
        return UUID.fromString(system(use, request).apply(tx, "actor/grant", () -> {
            if (requireActive(actor).kind() == Kind.PERSONAL || repository.authorized(actor, player, permission)) {
                throw new IllegalArgumentException("Ineligible or duplicate delegated authority");
            }
            UUID id = UUID.randomUUID();
            repository.grant(new Grant(id, actor, Objects.requireNonNull(player), Objects.requireNonNull(permission), false), tx);
            repository.audit(tx, actor, "GRANT", system(use, request).principal(), basis);
            return id.toString();
        }, actor, player, permission, basis));
    }

    public void revoke(Execution tx, SystemUse use, UUID grant, String basis, UUID request) {
        requireUse(use, SystemUse.AUTHORITY_ADMINISTRATION, basis);
        system(use, request).apply(tx, "actor/revoke", () -> {
            var existing = repository.grant(grant).orElseThrow(() -> new IllegalArgumentException("Unknown grant"));
            if (existing.revoked()) {
                throw new IllegalArgumentException("Grant already revoked");
            }
            repository.revoke(grant, tx);
            repository.audit(tx, existing.actor(), "REVOKE", system(use, request).principal(), basis);
            return grant.toString();
        }, grant, basis);
    }

    public void restrict(Execution tx, SystemUse use, UUID actor, boolean restricted, String basis, UUID request) {
        requireUse(use, SystemUse.RESTRICTION, basis);
        system(use, request).apply(tx, "actor/restrict", () -> {
            Status expected = restricted ? Status.ACTIVE : Status.RESTRICTED;
            if (byId(actor).status() != expected) {
                throw new IllegalArgumentException("Invalid actor status transition");
            }
            Status next = restricted ? Status.RESTRICTED : Status.ACTIVE;
            repository.status(actor, next);
            repository.audit(tx, actor, next.name(), system(use, request).principal(), basis);
            return next.name();
        }, actor, restricted, basis);
    }

    public boolean activePlayer(UUID player) {
        return repository.find(Kind.PERSONAL, player.toString()).filter(a -> a.status() == Status.ACTIVE).isPresent();
    }

    public Actor byId(UUID actor) {
        return repository.find(actor).orElseThrow(() -> new IllegalArgumentException("Unknown economic actor"));
    }

    public Actor requireActive(UUID id) {
        Actor actor = byId(id);
        if (actor.status() != Status.ACTIVE) {
            throw new IllegalArgumentException("Economic actor is not active");
        }
        return actor;
    }

    public Actor authorize(UUID player, UUID id, Permission permission) {
        Actor actor = byId(id);
        boolean safeOperation = permission == Permission.TRADE_CANCEL
                || permission == Permission.ACCOUNT_QUERY || permission == Permission.STOCK_QUERY;
        if (actor.status() == Status.TERMINATED || actor.status() == Status.RESTRICTED && !safeOperation) {
            throw new IllegalArgumentException("Actor status disallows this operation");
        }
        if (actor.kind() == Kind.PERSONAL ? !actor.source().equals(player.toString())
                : !repository.authorized(id, player, permission)) {
            throw new IllegalArgumentException("Executor has no authority for this actor and operation");
        }
        return actor;
    }

    private static EconomicRequest system(SystemUse use, UUID request) {
        return new EconomicRequest("system/" + use.name(), request);
    }

    private static void requireUse(SystemUse actual, SystemUse expected, String basis) {
        if (actual != expected || basis == null || basis.isBlank() || basis.length() > 240) {
            throw new IllegalArgumentException("Unauthorized or missing system basis");
        }
    }
}

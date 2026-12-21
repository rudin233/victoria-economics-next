package com.bbmurloc.victoriaeconomics.prototype;

import com.bbmurloc.victoriaeconomics.actor.ActorService;
import com.bbmurloc.victoriaeconomics.actor.ActorService.*;
import com.bbmurloc.victoriaeconomics.prototype.PrototypeRepository.*;
import com.bbmurloc.victoriaeconomics.time.EconomicScheduler.Execution;
import java.util.List;
import java.util.UUID;
import static com.bbmurloc.victoriaeconomics.prototype.Scenario.BALLOT_PERIOD;

/** Record-date voting. Only an executed resolution may replace M1 grants. */
public final class Governance {
    public enum Motion { APPOINT, DISMISS, LIST, RAISE, DIVIDEND, APPROVE, REJECT }
    public record Proposal(long id, int company, Motion motion, UUID target, long value, long deadline,
                           long total, long yes, long no, String status) {
        public String state(long tick) { return status.equals("OPEN") && tick >= deadline ? "EXPIRED" : status; }
    }
    public interface Port {
        List<Grant> mandates(UUID company);
        List<Proposal> proposals(int company);
        void record(Proposal proposal, UUID proposer);
        long weight(long id, UUID owner);
        void cast(long id, UUID owner, boolean yes, long tick);
        void resolve(long id, String status, long tick);
    }

    private final PrototypeRepository store;
    private final ActorService actors;
    Governance(PrototypeRepository store, ActorService actors) { this.store = store; this.actors = actors; }

    UUID manager(UUID company) {
        return store.mandates(company).stream().filter(g -> g.permission() == Permission.MANAGE_PRODUCTION)
                .map(Grant::player).findFirst().orElse(null);
    }

    String submit(Execution tx, Company f, UUID player, UUID owner, Motion motion, long value,
                  UUID target, java.util.function.Consumer<Proposal> capital) {
        long now = tx.at().tick();
        var history = store.proposals(f.number);
        Proposal last = history.isEmpty() ? null : history.getFirst();
        boolean pending = last != null && last.state(now).equals("OPEN");
        if (motion == Motion.APPROVE || motion == Motion.REJECT) {
            require(pending && value == last.id(), "Stale ballot");
            store.cast(last.id(), owner, motion == Motion.APPROVE, now);
        } else {
            require(!pending, "Open ballot");
            var shares = store.shares(f.actor);
            boolean holder = shares.stream().anyMatch(s -> s.owner().equals(owner) && s.units() > 0);
            UUID incumbent = manager(f.actor);
            require(holder || player.equals(incumbent), "No vote");
            if (motion == Motion.APPOINT) require(target != null && !target.equals(incumbent), "Choose online player");
            if (motion == Motion.DISMISS) require(incumbent != null, "No manager");
            if (motion == Motion.LIST) require(!f.listed, "Already public");
            if (motion == Motion.RAISE) require(!f.plan.offering(), "本轮已发起或已完成");
            if (motion == Motion.DIVIDEND) require(value > 0, "Amount must be positive");
            long total = shares.stream().mapToLong(Share::units).sum();
            var proposal = new Proposal(tx.sequence(), f.number, motion, target, value, Math.addExact(now, BALLOT_PERIOD),
                    total, 0, 0, "OPEN");
            store.record(proposal, owner);
            if (holder) store.cast(proposal.id(), owner, true, now);
        }
        var proposal = store.proposals(f.number).getFirst();
        String status = "OPEN";
        if (proposal.yes() > proposal.total() / 2) {
            status = "PASSED";
            switch (proposal.motion()) {
                case APPOINT, DISMISS -> replace(tx, f, proposal);
                case LIST -> f.listed = true;
                case RAISE, DIVIDEND -> capital.accept(proposal);
                default -> throw new IllegalStateException("Invalid proposal");
            }
            store.save(f);
        } else if (proposal.no() >= Math.ceilDiv(proposal.total(), 2)) status = "REJECTED";
        if (!status.equals("OPEN")) store.resolve(proposal.id(), status, now);
        tx.recordIntent("p12/govern/" + tx.sequence(), player + "/" + motion + "/" + proposal + "/" + status);
        return "#" + proposal.id() + " " + status;
    }

    private void replace(Execution tx, Company f, Proposal proposal) {
        if (store.commercialMode() && store.oreLocked(f.number)) throw new IllegalArgumentException("oreLocked");
        String basis = "p12/resolution/" + proposal.id();
        for (var grant : store.mandates(f.actor))
            actors.revoke(tx, SystemUse.AUTHORITY_ADMINISTRATION, grant.id(), basis, UUID.randomUUID());
        if (proposal.motion() == Motion.APPOINT) {
            for (var right : List.of(Permission.MANAGE_PRODUCTION, Permission.ISSUE_SHARES, Permission.DISTRIBUTE_PROFIT))
                actors.grant(tx, SystemUse.AUTHORITY_ADMINISTRATION, f.actor, proposal.target(), right, basis, UUID.randomUUID());
        }
    }
    private static void require(boolean ok, String message) { if (!ok) throw new IllegalArgumentException(message); }
}

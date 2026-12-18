package com.bbmurloc.victoriaeconomics.prototype;

import com.bbmurloc.victoriaeconomics.prototype.Scenario.Sector;
import com.bbmurloc.victoriaeconomics.time.EconomicScheduler.Execution;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Prototype-specific facts in the current M1 writer transaction. No shadow cash or stock quantities. */
public interface PrototypeRepository {
    record Region(UUID founder, UUID invited, boolean joined, UUID treasury, UUID residents, long tick,
                  long income, long purchased, long spending) {}
    record Batch(UUID id, UUID company, long start, long due, int workers, long payroll,
                 long input, long inputCost, long output) {}
    record Share(UUID owner, long units, long capital, long dividends) {}
    record Plan(boolean running, long quote, long ceiling, boolean offering, String reason) {}
    record Costs(long materials, long finished, long revenue, long cogs, long wages, long purchases) {
        public long profit() { return revenue - cogs; }
        public long operatingCash() { return revenue - wages - purchases; }
    }

    /** A short-lived transaction-local working copy. Only the application can change its plan and costs. */
    final class Company {
        public final Sector sector;
        public final UUID actor;
        public final String asset;
        Plan plan;
        Costs costs;

        public Company(Sector sector, UUID actor, String asset, Plan plan, Costs costs) {
            this.sector = sector;
            this.actor = actor;
            this.asset = asset;
            this.plan = plan;
            this.costs = costs;
        }

        public Plan plan() { return plan; }
        public Costs costs() { return costs; }

        void reason(String reason) {
            plan = new Plan(plan.running(), plan.quote(), plan.ceiling(), plan.offering(), reason);
        }
    }

    Optional<Region> region();
    void save(Region region);
    Company company(Sector sector);
    void save(Company firm);
    Optional<Batch> active(UUID company);
    void start(Batch batch);
    void complete(UUID batch, long tick);
    List<Share> shares(UUID company);
    void issue(Execution tx, UUID company, Share share);
    void distribute(UUID company, UUID owner, long amount);
}

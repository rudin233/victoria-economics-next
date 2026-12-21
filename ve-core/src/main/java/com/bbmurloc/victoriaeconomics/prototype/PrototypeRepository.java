package com.bbmurloc.victoriaeconomics.prototype;

import com.bbmurloc.victoriaeconomics.prototype.Scenario.Sector;
import com.bbmurloc.victoriaeconomics.time.EconomicScheduler.Execution;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Prototype-specific facts in the current M1 writer transaction. No shadow cash or stock quantities. */
public interface PrototypeRepository extends City.Port, Industry.Port, Freight.Port, Projects.Port, OreTrade.Port, Governance.Port, Negotiations.Port, Research.Port, ArrowAuction.Port {
    boolean commercialMode();
    record Region(UUID founder, UUID invited, boolean joined, UUID treasury, UUID residents, long tick,
                  long income, long purchased, long spending) {}
    record Batch(UUID id, UUID company, long start, long due, int workers, long payroll,
                 long input, long inputCost, long output, Research.Method method) {}
    record Share(UUID owner, long units, long capital, long dividends, long basis, long realized) {
        public Share(UUID owner, long units, long capital, long dividends) {
            this(owner, units, capital, dividends, capital, 0);
        }
    }
    record Order(long id, UUID firm, UUID owner, boolean bid, long price, long remaining, UUID hold) {}
    record Fill(UUID firm, UUID buyer, UUID seller, long units, long price, long bid, long ask, long tick) {}
    List<Order> book(UUID firm);
    void place(Order order, long tick);
    void reduce(Order order, long units);
    void fill(Fill fill);
    List<Fill> fills(UUID firm);
    void position(Execution tx, UUID firm, Share position);
    record Plan(boolean running, long quote, long ceiling, boolean offering, String reason) {}
    record Costs(long materials, long finished, long revenue, long cogs, long wages, long purchases,
                 long loss, long retired) {
        public Costs(long materials, long finished, long revenue, long cogs, long wages, long purchases) {
            this(materials, finished, revenue, cogs, wages, purchases, 0, 0);
        }
        Costs writeOff(long inputs, long payroll, long equipment) {
            return new Costs(materials, finished, revenue, cogs, Math.addExact(wages, payroll), purchases,
                    Math.addExact(loss, inputs + payroll + equipment), Math.addExact(retired, equipment));
        }
        public long profit() { return revenue - cogs - loss; }
        public long operatingCash() { return revenue - wages - purchases; }
    }

    /** A short-lived transaction-local working copy. Only the application can change its plan and costs. */
    final class Company {
        public final Sector sector;
        public final UUID actor;
        public final String asset;
        public final int number;
        public final String name;
        public final int district;
        public ProductionPolicy policy = ProductionPolicy.DEFAULT;
        public Scenario.Wage wage = Scenario.Wage.STANDARD;
        public long localRate, rawFinished, dayDirect;
        public boolean local() { return number >= Scenario.LOCAL_START; }
        public Research.Method method = Research.Method.STANDARD;
        public int workers() { return method == Research.Method.STANDARD ? sector.workers : method.workers; }
        public int input() { return method == Research.Method.STANDARD ? sector.input / (local() ? 2 : 1) : method.wheat; }
        public int output() {
            if (method != Research.Method.STANDARD) return method.bread;
            int normal = sector == Sector.FARM ? Scenario.REGIONS.get(district).wheat() : sector.output;
            if (local() && normal % 2 != 0) throw new IllegalArgumentException("Local batch must be divisible by two");
            return local() ? normal / 2 : normal;
        }
        public long fuelCost;
        public boolean listed;
        public int round;
        Plan plan;
        Costs costs;

        public Company(Sector sector, UUID actor, String asset, Plan plan, Costs costs) {
            this(sector, actor, asset, plan, costs, sector.ordinal() + 1, sector.label, 0);
        }

        public Company(Sector sector, UUID actor, String asset, Plan plan, Costs costs, int number, String name, int district) {
            this.number = number;
            this.name = name;
            this.district = district;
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
    record Site(int x, int y, int z, Sector type) {
        public String key() { return x + ":" + y + ":" + z; }
        public static Site parse(String key, Sector type) {
            var p = key.split(":");
            return new Site(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]), type);
        }
    }
    record Machine(int id, int company, Site site, long cost, int idle, int health, int credit, boolean working) {}
    record Sale(long tick, long price, long quantity) {}
    List<Sale> history(int district, String good, int limit);
    long extracted(int district, Sector sector);
    List<Machine> machines();
    void save(Machine machine);
    List<Company> companies();
    default Company company(int number) {
        return companies().stream().filter(f -> f.number == number).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown firm"));
    }
    default Company company(Sector sector) { return company(sector.ordinal() + 1); }
    void save(Company firm);
    Optional<Batch> active(UUID company);
    void start(Batch batch);
    void complete(UUID batch, long tick);
    List<Share> shares(UUID company);
    void issue(Execution tx, UUID company, Share share);
    void distribute(UUID company, UUID owner, long amount);
    int grants();
    int publicKits();

    record Local(int district, UUID residents, long income, long purchased, long spending) {}
    record Shipment(UUID id, int buyer, String good, long quantity, long landed, long due) {}
    List<Local> locals();
    void save(Local local);
    List<Shipment> cargo();
    void ship(Shipment shipment);
    void deliver(UUID id, long tick);

    void observe(int company, long tick, Operations delta);
    Operations operations(int company, long day);


    record Demand(int district, long tick, Scenario.Tier tier, long need, long bought, long spent, long budget) {
        public long unmet() { return need - bought; }
        public String fulfillment() { return Operations.percent(bought, need); }
    }
    void consume(Demand result);
    List<Demand> demand(long tick);


    int nextMachine();
    void retire(int machine, long tick, UUID executor);
    void abort(UUID batch);


    long arrival(int machine);
    void move(int machine, int source, int destination, long tick, long due, UUID basis);
    long sales(int district, String good, long since);
    default boolean hasSlot(int firm) {
        return machines().stream().filter(m -> m.company() == firm).count()
                + cargo().stream().filter(x -> x.buyer() == firm && x.good().equals(Scenario.TOOL)).count() < Scenario.MACHINES;
    }


    record Rates(long day, long base, long commercial, long local, long anchor) {}
    Rates rates(int district);
    void rates(int district, Rates rates);
    record Sample(long payroll, long hours) {
        public long mean() { return hours == 0 ? 0 : (payroll + hours / 2) / hours; }
    }
    Sample sample(int district, long start, long end, boolean local);

}

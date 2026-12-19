package com.bbmurloc.victoriaeconomics.prototype;

import java.util.UUID;

/** Adjustable isolated prototype assumptions. Money in hundredths, duration in public economic ticks.
 * Use a fresh test world when changing these inputs. */
public final class Scenario {
    private Scenario() {}

    public static final int POPULATION = 100, DEMAND = 10, PERIOD = 20;
    public static final int INCOME_PERCENT = 90, WEALTH_PERCENT = 10;
    public static final long PLAYER = 100_000, WEALTH = 20_000, SUPPLY = PLAYER * 2 + WEALTH;
    public static final int FOUNDER_UNITS = 20, NEW_UNITS = 10;
    public static final long ISSUE_PRICE = 1_000, MAX_QUOTE = 100_000;
    public static final String WHEAT = "ve:wheat", BREAD = "ve:bread";
    public static final String ORE = "ve:raw_iron", COAL = "ve:coal", INGOT = "ve:iron_ingot", TOOL = "ve:machine_tool";
    public static final int ORE_DEPOSIT = 3600, COAL_DEPOSIT = 2400, FUEL = 5;
    public static final long INDUSTRIAL_LIMIT = 230;
    // Integrated experiment, isolated from archived worlds. Fixed equipment stock is finite.
    public static final long BALLOT_PERIOD = com.bbmurloc.victoriaeconomics.time.EconomicCalendar.DEFAULT.dayLength();
    public static final int BOOK_LIMIT = 32, ORDER_LIMIT = 10000, CHART = 16;
    public static final int PLAYERS = 12, FIRMS = 24, MACHINES = 4, KIT_POOL = 32;
    public static final int GRACE = 60, WEAR = 1, HEALTH_FLOOR = 0, STAFF = 400;
    public record IdleCurve(int grace, int decline, int floor) {
        public int health(int previous, int debt, boolean used) {
            return used || debt <= grace ? previous : Math.max(floor, previous - decline);
        }
    }
    public static final IdleCurve IDLE = new IdleCurve(GRACE, WEAR, HEALTH_FLOOR);
    public static int idleDebt(int previous, boolean used) {
        return used ? Math.max(0, previous - 1) : Math.incrementExact(previous);
    }
    public static final long KIT_COST = 3000, CAPITAL_LIMIT = 100_000;
    public record District(int workers, int demand, long wealth, int wagePercent, int wheat, int ore, int coal) {}
    public static final java.util.List<District> REGIONS = java.util.List.of(
            new District(STAFF, DEMAND, WEALTH, 100, 30, ORE_DEPOSIT, COAL_DEPOSIT),
            new District(250, 8, 15000, 85, 24, 9000, 5400),
            new District(500, 16, 35000, 115, 36, 1800, 1200));
    public static final int MACHINE_LOAD = 10;
    public static final int MAX_SHIPMENTS = 8, EDGE = 128, FREIGHT = 3;
    public static int district(int x, int z) { return x < -EDGE ? 1 : x >= EDGE ? 2 : 0; }
    public static int distance(int a, int b) { return a == b ? 0 : a == 0 || b == 0 ? 1 : 2; }
    public static long supply() { return PLAYERS * PLAYER + REGIONS.stream().mapToLong(District::wealth).sum(); }
    public static final java.util.List<Sector> DEMO = java.util.List.of(Sector.FARM, Sector.BAKERY);
    // Reserved system executor identities, never supplied by a player or bound to a personal actor.
    static final UUID SALES = new UUID(0, 101), PROCUREMENT = new UUID(0, 102), HOUSEHOLDS = new UUID(0, 103);

    // Per round. One basic ration, heating fuel and occasional fittings for household use.
    public enum Tier {
        BASIC(Sector.BAKERY, 1, INCOME_PERCENT, WEALTH_PERCENT, 0),
        COMFORT(Sector.PIT, 3, 12, 2, 2_000),
        DURABLE(Sector.MILL, 8, 4, 1, 10_000);
        public final Sector supplier;
        private final int divisor, incomeRate, wealthRate, threshold;
        Tier(Sector supplier, int divisor, int incomeRate, int wealthRate, int threshold) {
            this.supplier = supplier;
            this.divisor = divisor;
            this.incomeRate = incomeRate;
            this.wealthRate = wealthRate;
            this.threshold = threshold;
        }
        public int need(District district) { return district.demand() / divisor; }
        public long budget(long wages, long savings) {
            return (wages * incomeRate + Math.max(0, savings - threshold) * wealthRate) / 100;
        }
    }

    public enum Sector {
        FARM("示范农场", "plain/plot-01", WHEAT, 60, 900, 0, 30, 300, 40),
        BAKERY("面包厂", "plain/oven-01", BREAD, 40, 800, 30, 10, 100, 260),
        MINE("铁矿场", "mine", ORE, 30, 600, 0, 20, 200, 40),
        PIT("煤场", "pit", COAL, 20, 400, 0, 20, 200, 30),
        MILL("冶炼厂", "mill", INGOT, 25, 500, 10, 10, 100, 130),
        WORKS("机床厂", "works", TOOL, 30, 600, 10, 1, 10, 2400);

        public String material() {
            return switch (this) {
                case BAKERY -> WHEAT;
                case MILL -> ORE;
                case WORKS -> INGOT;
                default -> "";
            };
        }

        public boolean needs(String id) { return material().equals(id) || this == MILL && COAL.equals(id); }

        public final String label, asset, good;
        public final int workers, input, output, capacity;
        public final long payroll, quote;

        Sector(String label, String asset, String good, int workers, long payroll, int input,
               int output, int capacity, long quote) {
            this.label = label;
            this.asset = asset;
            this.good = good;
            this.workers = workers;
            this.payroll = payroll;
            this.input = input;
            this.output = output;
            this.capacity = capacity;
            this.quote = quote;
        }
    }
}

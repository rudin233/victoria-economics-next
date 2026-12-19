package com.bbmurloc.victoriaeconomics.prototype;

import com.bbmurloc.victoriaeconomics.accounting.Accounting;
import com.bbmurloc.victoriaeconomics.accounting.Money;
import com.bbmurloc.victoriaeconomics.actor.ActorService;
import com.bbmurloc.victoriaeconomics.actor.ActorService.Permission;
import com.bbmurloc.victoriaeconomics.inventory.Inventory;
import com.bbmurloc.victoriaeconomics.prototype.PrototypeRepository.*;
import com.bbmurloc.victoriaeconomics.settlement.Settlement;
import com.bbmurloc.victoriaeconomics.time.EconomicScheduler.*;
import java.util.UUID;

import static com.bbmurloc.victoriaeconomics.prototype.Scenario.*;
import static com.bbmurloc.victoriaeconomics.prototype.Scenario.Sector.*;
import static java.lang.Math.addExact;

/** One rolling schedule for the isolated region. The clock commits the entire boundary or none of it. */
final class Production {
    private final PrototypeRepository store;
    private final ActorService actors;
    private final Accounting money;
    private final Inventory stock;
    private final Settlement market;
    private final java.util.function.Predicate<Site> sites;

    boolean valid(Site site) { return site != null && sites != null && sites.test(site); }

    Production(PrototypeRepository store, ActorService actors, Accounting money, Inventory stock, Settlement market, java.util.function.Predicate<Site> sites) {
        this.sites = sites;
        this.store = store;
        this.actors = actors;
        this.money = money;
        this.stock = stock;
        this.market = market;
    }

    Inventory.Key key(UUID owner, String good) {
        return new Inventory.Key(owner, stock.depot().id(), good);
    }

    long available(UUID owner, String good) {
        return stock.position(key(owner, good)).available();
    }

    int employed() {
        int workers = 0;
        for (var firm : store.companies()) {
            workers += store.active(firm.actor).map(Batch::workers).orElse(0);
        }
        return workers;
    }

    void pulse(Execution tx) {
        Region r = store.region().orElseThrow();
        long now = tx.scheduledAt().tick();
        if (now <= r.tick()) throw new IllegalStateException("Repeated regional boundary");
        var firms = store.companies();
        var machines = store.machines();
        long wealth = money.account(r.residents()).available();
        long wages = 0;
        for (Company f : firms) {
            boolean ready = machines.stream().filter(m -> m.company() == f.number && m.working())
                    .allMatch(m -> valid(m.site()));
            if (ready) wages += finish(tx, f, r.residents());
            else f.reason("Check site");
        }
        long budget = (wages * INCOME_PERCENT + wealth * WEALTH_PERCENT) / 100;
        long loaves = 0;
        long spent = 0;
        var sellers = firms.stream().sorted(java.util.Comparator.comparingLong(f -> f.plan.quote())).toList();
        for (Company f : sellers) {
            if (f.sector != BAKERY || !canTrade(f, r.residents(), HOUSEHOLDS)) continue;
            long q = Math.min(DEMAND - loaves, Math.min(available(f.actor, BREAD), (budget - spent) / f.plan.quote()));
            if (q > 0) {
                UUID sale = sell(tx, f, r.residents(), HOUSEHOLDS, q);
                stock.consume(tx, key(r.residents(), BREAD), q, sale);
                loaves += q;
                spent += q * f.plan.quote();
            }
        }
        int free = (sites == null ? POPULATION : STAFF) - employed();
        for (Company f : firms) {
            if (store.active(f.actor).isPresent()) continue;
            var assets = machines.stream().filter(m -> m.company() == f.number).toList();
            var ready = assets.stream().filter(m -> valid(m.site()) && m.credit() + m.health() >= 100).toList();
            int lines = f.number <= 2 ? 1 : ready.size();
            int used = 0;
            while (lines > 0 && used == 0) {
                used = start(tx, f, sellers, r.residents(), free, lines--);
            }
            if (used == 0 && f.number > 2 && ready.isEmpty()) f.reason("No capacity");
            free -= used;
            for (Machine m : assets) {
                boolean working = ready.contains(m) && ready.indexOf(m) < used / f.sector.workers;
                int idle = working || m.working() ? 0 : m.idle() + 1;
                int health = idle <= GRACE ? m.health() : Math.max(HEALTH_FLOOR, m.health() - WEAR);
                int credit = valid(m.site()) ? Math.min(100, m.credit() + m.health() - (working ? 100 : 0)) : 0;
                store.save(new Machine(m.id(), f.number, m.site(), m.cost(), idle, health, credit, working));
            }
        }
        firms.forEach(store::save);
        store.save(new Region(r.founder(), r.invited(), r.joined(), r.treasury(), r.residents(), now,
                wages, loaves, spent));
    }

    private boolean eligible(Company firm, UUID residents) {
        return (firm.number > 2 || firm.asset.equals(firm.sector.asset))
                && actors.byId(firm.actor).status() == ActorService.Status.ACTIVE
                && actors.byId(residents).status() == ActorService.Status.ACTIVE;
    }

    private long finish(Execution tx, Company firm, UUID residents) {
        Batch b = store.active(firm.actor).orElse(null);
        if (b == null || b.due() > tx.at().tick()) return 0;
        if (!eligible(firm, residents)) {
            firm.reason("主体或资产受限，待核验");
            return 0;
        }
        store.complete(b.id(), tx.at().tick());
        money.payPayroll(tx, firm.actor, residents, b.id(), b.payroll());
        stock.produce(tx, key(firm.actor, firm.sector.good), b.output(), b.id());
        var c = firm.costs;
        firm.costs = new Costs(c.materials(), addExact(c.finished(), addExact(b.inputCost(), b.payroll())),
                c.revenue(), c.cogs(), addExact(c.wages(), b.payroll()), c.purchases());
        firm.reason("已完工");
        tx.recordIntent("p01/done/" + b.id(), "BatchCompleted/" + firm.actor + "/" + b.output());
        return b.payroll();
    }

    private int start(Execution tx, Company firm, java.util.List<Company> sellers, UUID residents, int free, int lines) {
        if (store.active(firm.actor).isPresent()) return 0;
        if (!firm.plan.running()) return waitFor(firm, "已停产");
        Sector s = firm.sector;
        int workers = s.workers * lines, input = s.input * lines, output = s.output * lines;
        long payroll = s.payroll * lines;
        if (!eligible(firm, residents)) return waitFor(firm, "主体或资产受限");
        if (free < workers) return waitFor(firm, "劳动力不足");
        // Exclusive asset and one unfinished batch per company. Only production can add its finished good.
        if (stock.position(key(firm.actor, s.good)).total() > s.capacity - output) return waitFor(firm, "成品仓满");
        long funds = money.account(firm.actor).available();
        if (funds < payroll) return waitFor(firm, "工资资金不足");
        long material = 0;
        UUID id = UUID.randomUUID();
        if ((s == MINE || s == PIT) && store.extracted(firm.district, s) + output >
                (s == MINE ? ORE_DEPOSIT : COAL_DEPOSIT)) return waitFor(firm, "Deposit exhausted");
        if (input > 0) {
            var inputs = new java.util.LinkedHashMap<String, Integer>();
            inputs.put(s.material(), input);
            if (s == MILL) inputs.put(COAL, FUEL * lines);
            var orders = new java.util.LinkedHashMap<Company, Long>();
            long required = payroll;
            // Price and fund the whole recipe before committing any automatic purchases.
            for (var part : inputs.entrySet()) {
                String good = part.getKey();
                long missing = part.getValue() - available(firm.actor, good);
                if (missing <= 0) continue;
                Company supplier = sellers.stream().filter(candidate -> candidate.sector.good.equals(good)
                        && available(candidate.actor, good) >= missing && canTrade(candidate, firm.actor, PROCUREMENT))
                        .findFirst().orElse(null);
                if (supplier == null) return waitFor(firm, "Missing " + good);
                if (supplier.plan.quote() > firm.plan.ceiling())
                    return waitFor(firm, s == BAKERY ? "麦价高于采购上限" : "Above limit");
                required = addExact(required, Math.multiplyExact(missing, supplier.plan.quote()));
                orders.put(supplier, missing);
            }
            if (funds < required) return waitFor(firm, "采购资金不足");
            for (var order : orders.entrySet()) {
                String failure = purchase(tx, order.getKey(), firm, order.getValue(), firm.plan.ceiling(), payroll);
                if (failure != null) throw new IllegalStateException(failure);
            }
            long fuel = firm.fuelCost;
            for (var part : inputs.entrySet()) {
                String good = part.getKey();
                long cost = allocate(COAL.equals(good) ? fuel : firm.costs.materials() - fuel,
                        available(firm.actor, good), part.getValue());
                if (COAL.equals(good)) firm.fuelCost -= cost;
                material = addExact(material, cost);
                stock.consume(tx, key(firm.actor, good), part.getValue(), id);
            }
        }
        money.reservePayroll(tx, firm.actor, id, payroll);
        var c = firm.costs;
        firm.costs = new Costs(c.materials() - material, c.finished(), c.revenue(), c.cogs(), c.wages(), c.purchases());
        long now = tx.at().tick();
        store.start(new Batch(id, firm.actor, now, addExact(now, PERIOD), workers, payroll, input, material, output));
        firm.reason("生产中");
        return workers;
    }

    private int waitFor(Company firm, String reason) {
        firm.reason(reason);
        return 0;
    }

    String purchase(Execution tx, Company farm, Company bakery, long quantity, long limit, long payroll) {
        if (quantity <= 0 || quantity > FARM.capacity - stock.position(key(bakery.actor, farm.sector.good)).total()) return "原料仓容量不足";
        if (!canTrade(farm, bakery.actor, PROCUREMENT)) return "交易权限受限";
        if (farm.plan.quote() > limit) return "麦价高于采购上限";
        if (quantity > available(farm.actor, farm.sector.good)) return "农场小麦不足";
        long amount = Math.multiplyExact(quantity, farm.plan.quote());
        if (money.account(bakery.actor).available() < addExact(amount, payroll)) return "采购资金不足";
        sell(tx, farm, bakery.actor, PROCUREMENT, quantity);
        if (farm.sector == PIT) bakery.fuelCost = addExact(bakery.fuelCost, amount);
        var c = bakery.costs;
        bakery.costs = new Costs(addExact(c.materials(), amount), c.finished(), c.revenue(), c.cogs(),
                c.wages(), addExact(c.purchases(), amount));
        return null;
    }

    private boolean canTrade(Company seller, UUID buyer, UUID agent) {
        try {
            actors.authorize(SALES, seller.actor, Permission.TRADE_OFFER);
            actors.authorize(agent, buyer, Permission.TRADE_ACCEPT);
            return true;
        } catch (IllegalArgumentException restricted) {
            return false;
        }
    }

    private UUID sell(Execution tx, Company seller, UUID buyer, UUID agent, long quantity) {
        long amount = Math.multiplyExact(quantity, seller.plan.quote());
        String good = seller.sector.good;
        var c = seller.costs;
        if (available(seller.actor, good) < quantity) throw new IllegalArgumentException("Insufficient stock");
        long cost = allocate(c.finished(), stock.position(key(seller.actor, good)).total(), quantity);
        var offer = market.offer(tx, SALES, seller.actor, buyer, good, quantity, new Money(amount), UUID.randomUUID());
        UUID settlement = market.accept(tx, agent, buyer, offer.id(), UUID.randomUUID());
        seller.costs = new Costs(c.materials(), c.finished() - cost, addExact(c.revenue(), amount),
                addExact(c.cogs(), cost), c.wages(), c.purchases());
        return settlement;
    }

    // Moving average. Any fractional minor unit stays with the unsold balance.
    private long allocate(long cost, long total, long quantity) {
        return Math.multiplyExact(cost, quantity) / total;
    }

    UUID capital(Execution tx, Company seller, Company buyer, long limit) {
        if (seller.plan.quote() > limit) throw new IllegalArgumentException("Above limit");
        UUID id = sell(tx, seller, buyer.actor, PROCUREMENT, 1);
        stock.consume(tx, key(buyer.actor, TOOL), 1, id);
        return id;
    }
}

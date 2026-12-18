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

    Production(PrototypeRepository store, ActorService actors, Accounting money, Inventory stock, Settlement market) {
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
        for (var sector : Sector.values()) {
            workers += store.active(store.company(sector).actor).map(Batch::workers).orElse(0);
        }
        return workers;
    }

    void pulse(Execution tx) {
        Region r = store.region().orElseThrow();
        long now = tx.scheduledAt().tick();
        if (now <= r.tick()) throw new IllegalStateException("Repeated regional boundary");
        Company farm = store.company(FARM);
        Company bakery = store.company(BAKERY);
        long wealth = money.account(r.residents()).available();
        long wages = finish(tx, farm, r.residents()) + finish(tx, bakery, r.residents());
        long budget = (wages * INCOME_PERCENT + wealth * WEALTH_PERCENT) / 100;
        long loaves = 0;
        if (canTrade(bakery, r.residents(), HOUSEHOLDS)) {
            loaves = Math.min(DEMAND, Math.min(available(bakery.actor, BREAD), budget / bakery.plan.quote()));
            if (loaves > 0) {
                UUID sale = sell(tx, bakery, r.residents(), HOUSEHOLDS, loaves);
                stock.consume(tx, key(r.residents(), BREAD), loaves, sale);
            }
        }
        int free = POPULATION - employed();
        free -= start(tx, farm, farm, r.residents(), free);
        start(tx, bakery, farm, r.residents(), free);
        store.save(farm);
        store.save(bakery);
        store.save(new Region(r.founder(), r.invited(), r.joined(), r.treasury(), r.residents(), now,
                wages, loaves, loaves * bakery.plan.quote()));
    }

    private boolean eligible(Company firm, UUID residents) {
        return firm.asset.equals(firm.sector.asset)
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

    private int start(Execution tx, Company firm, Company farm, UUID residents, int free) {
        if (store.active(firm.actor).isPresent()) return 0;
        if (!firm.plan.running()) return waitFor(firm, "已停产");
        Sector s = firm.sector;
        if (!eligible(firm, residents)) return waitFor(firm, "主体或资产受限");
        if (free < s.workers) return waitFor(firm, "劳动力不足");
        // Exclusive asset and one unfinished batch per company. Only production can add its finished good.
        if (stock.position(key(firm.actor, s.good)).total() > s.capacity - s.output) return waitFor(firm, "成品仓满");
        long funds = money.account(firm.actor).available();
        if (funds < s.payroll) return waitFor(firm, "工资资金不足");
        long material = 0;
        UUID id = UUID.randomUUID();
        if (s.input > 0) {
            long missing = s.input - available(firm.actor, WHEAT);
            if (missing > 0) {
                String failure = purchase(tx, farm, firm, missing, firm.plan.ceiling(), s.payroll);
                if (failure != null) return waitFor(firm, failure);
            }
            material = allocate(firm.costs.materials(), stock.position(key(firm.actor, WHEAT)).total(), s.input);
            stock.consume(tx, key(firm.actor, WHEAT), s.input, id);
        }
        money.reservePayroll(tx, firm.actor, id, s.payroll);
        var c = firm.costs;
        firm.costs = new Costs(c.materials() - material, c.finished(), c.revenue(), c.cogs(), c.wages(), c.purchases());
        long now = tx.at().tick();
        store.start(new Batch(id, firm.actor, now, addExact(now, PERIOD), s.workers, s.payroll, s.input, material, s.output));
        firm.reason("生产中");
        return s.workers;
    }

    private int waitFor(Company firm, String reason) {
        firm.reason(reason);
        return 0;
    }

    String purchase(Execution tx, Company farm, Company bakery, long quantity, long limit, long payroll) {
        if (quantity <= 0 || quantity > FARM.capacity - stock.position(key(bakery.actor, WHEAT)).total()) return "原料仓容量不足";
        if (!canTrade(farm, bakery.actor, PROCUREMENT)) return "交易权限受限";
        if (farm.plan.quote() > limit) return "麦价高于采购上限";
        if (quantity > available(farm.actor, WHEAT)) return "农场小麦不足";
        long amount = Math.multiplyExact(quantity, farm.plan.quote());
        if (money.account(bakery.actor).available() < addExact(amount, payroll)) return "采购资金不足";
        sell(tx, farm, bakery.actor, PROCUREMENT, quantity);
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
}

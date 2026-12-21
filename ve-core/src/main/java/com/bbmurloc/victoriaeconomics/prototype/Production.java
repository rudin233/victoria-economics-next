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
    final Inventory stock;
    private final Settlement market;
    private final java.util.function.Predicate<Site> sites;

    boolean valid(Site site) { return site != null && sites != null && sites.test(site); }

    final java.util.function.Supplier<City.Survey> survey;

    private boolean usable(Machine machine) {
        return valid(machine.site()) && permits(machine.company(),machine.site());
    }

    boolean permits(int firm,Site site) {
        return City.permits(store,actors,survey.get(),firm,site);
    }

    Production(PrototypeRepository store, ActorService actors, Accounting money, Inventory stock, Settlement market, java.util.function.Predicate<Site> sites,java.util.function.Supplier<City.Survey> survey) {
        this.survey=survey;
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

    int employed() { return employed(0); }

    int employed(int district) {
        int workers = 0;
        for (var firm : store.companies()) {
            if (firm.district == district) workers += store.active(firm.actor).map(Batch::workers).orElse(0);
        }
        return workers;
    }

    void pulse(Execution tx) {
        Region r = store.region().orElseThrow();
        long now = tx.scheduledAt().tick();
        if (now <= r.tick()) throw new IllegalStateException("Repeated regional boundary");
        var all = store.companies();
        for (Shipment shipment : store.cargo()) {
            if (shipment.due() <= now) arrive(tx, all.get(shipment.buyer() - 1), shipment);
        }
        var plain = cycle(tx, all, new Local(0, r.residents(), 0, 0, 0));
        for (Local area : store.locals()) store.save(cycle(tx, all, area));
        for (Company buyer : all) {
            if (buyer.policy.imports() && buyer.plan.running() && buyer.sector.input > 0)
                replenish(tx, buyer, all, r.treasury());
        }
        store.save(new Region(r.founder(), r.invited(), r.joined(), r.treasury(), r.residents(), now,
                plain.income(), plain.purchased(), plain.spending()));
    }

    private Local cycle(Execution tx, java.util.List<Company> all, Local r) {
        var def = REGIONS.get(r.district());
        var firms = all.stream().filter(f -> f.district == r.district()).toList();
        Rates rates = Labour.update(store, r.district(), tx.at().tick(), firms);
        var machines = store.machines();
        long wealth = money.account(r.residents()).available();
        long wages = 0;
        for (Company f : firms) {
            boolean ready = machines.stream().filter(m -> m.company() == f.number && m.working())
                    .allMatch(m -> usable(m));
            wages += finish(tx, f, r.residents(), ready);
        }
        var sellers = ProductionPolicy.offers(firms.stream()
                .filter(x -> available(x.actor,x.sector.good) > 0).toList(), tx.at().tick());
        Demand bread = consume(tx, r, sellers, Tier.BASIC, budget(wages,wealth));
        long spent = bread.spent();
        int free = (sites == null ? POPULATION : def.workers()) - employed(r.district());

        for (Company f : sites == null ? firms : Labour.priority(firms, rates, tx.at().tick())) {
            boolean suspended = store.active(f.actor).isPresent();
            var assets = machines.stream().filter(m -> m.company() == f.number).toList();
            if (suspended) continue;
            var ready = assets.stream().filter(m -> m.health() > 0 && usable(m) && m.credit() + m.health() >= 100).toList();
            int possible = f.number <= 2 || f.local() ? 1 : ready.size();
            int output = f.output();
            int lines = f.policy.scale(possible, output, stock.position(key(f.actor, f.sector.good)).total());
            if (!f.plan.running()) f.reason("已停产");
            else if (possible == 0) f.reason(assets.stream().anyMatch(m -> m.site() != null &&
                    (!usable(m) || m.health() == 0)) ? "Check site" : "No capacity");
            else if (lines == 0) f.reason("At target");
            int used = 0;
            while (lines > 0 && used == 0) {
                used = start(tx, f, sellers, r.residents(), free, lines--, rates);
            }

            free -= used;
            store.observe(f.number, tx.at().tick(), Operations.capacity(used / f.workers(),
                    f.number <= 2 || f.local() ? 1 : assets.stream().filter(m -> m.site() != null).count()));
            for (Machine m : assets) {
                boolean working = ready.contains(m) && ready.indexOf(m) < used / f.workers();
                int credit = m.credit();
                if (!usable(m) || m.health() == 0) credit = 0;
                else if (working) credit += m.health() - 100;
                else if (f.plan.running() && credit + m.health() < 100) credit += m.health();
                store.save(new Machine(m.id(), f.number, m.site(), m.cost(), m.idle(), m.health(), credit, working));
            }
        }
        // Essential food clears before industrial inputs. Optional purchases use only remaining goods and cash.
        if (sites != null) {
            for (var tier : Tier.values()) if (tier != Tier.BASIC)
                spent += consume(tx, r, sellers, tier, bread.budget() - spent).spent();
        }
        firms.forEach(store::save);
        return new Local(r.district(), r.residents(), wages, bread.bought(), spent);
    }

    private boolean eligible(Company firm, UUID residents) {
        return (firm.number > 2 || firm.asset.equals(firm.sector.asset))
                && actors.byId(firm.actor).status() == ActorService.Status.ACTIVE
                && actors.byId(residents).status() == ActorService.Status.ACTIVE;
    }

    private long finish(Execution tx, Company firm, UUID residents, boolean ready) {
        Batch b = store.active(firm.actor).orElse(null);
        if (b == null || b.due() > tx.at().tick()) return 0;
        if (!eligible(firm, residents)) {
            firm.reason("主体或资产受限，待核验");
            return 0;
        }
        store.complete(b.id(), tx.at().tick());
        money.payPayroll(tx, firm.actor, residents, b.id(), b.payroll());
        if (!ready) {
            // All contracted labour is owed at maturity, even for a lost batch. No new goods.
            store.abort(b.id());
            firm.costs = firm.costs.writeOff(b.inputCost(), b.payroll(), 0);
            store.observe(firm.number, tx.at().tick(), new Operations(0,0,0,0,0,-b.payroll(),0,0,0,
                    b.payroll(),b.inputCost() + b.payroll()));
            firm.reason("Check site");
            tx.recordIntent("p12/abort/" + b.id(), firm.actor + "/" + b.inputCost() + "/" + b.payroll());
            return b.payroll();
        }
        if (firm.local()) firm.rawFinished = addExact(firm.rawFinished,b.inputCost());
        stock.produce(tx, key(firm.actor, firm.sector.good), b.output(), b.id());
        var c = firm.costs;
        firm.costs = new Costs(c.materials(), addExact(c.finished(), addExact(b.inputCost(), b.payroll())),
                c.revenue(), c.cogs(), addExact(c.wages(), b.payroll()), c.purchases(), c.loss(), c.retired());
        store.observe(firm.number, tx.at().tick(), Operations.production(b.output(), b.inputCost() + b.payroll(), b.payroll()));
        firm.reason("已完工");
        tx.recordIntent("p01/done/" + b.id(), "BatchCompleted/" + firm.actor + "/" + b.output());
        return b.payroll();
    }

    private int start(Execution tx, Company firm, java.util.List<Company> sellers, UUID residents, int free, int lines, Rates rates) {
        if (store.active(firm.actor).isPresent()) return 0;
        if (sites != null && !firm.local() && store.mandates(firm.actor).stream()
                .noneMatch(g -> g.permission() == Permission.MANAGE_PRODUCTION)) return waitFor(firm,"No manager");
        if (!firm.plan.running()) return waitFor(firm, "已停产");
        Sector s = firm.sector;
        if (!Research.permits(store, firm, firm.method, tx.at().tick())) return waitFor(firm, "lockedMethod");
        if (store.commercialMode() && (s == MINE || s == PIT)) return waitFor(firm,"physicalOnly");
        int workers = firm.workers() * lines, input = firm.input() * lines, output = firm.output() * lines;
        var district = REGIONS.get(firm.district);

        long payroll = sites == null ? s.payroll * lines : Labour.rate(firm, rates) * workers;
        if (payroll == 0) return waitFor(firm, "No proceeds");
        if (!eligible(firm, residents)) return waitFor(firm, "主体或资产受限");
        if (free < workers) return waitFor(firm, "劳动力不足");
        // Includes holds on incoming goods. Shipment placement also accounts for this batch.
        if (stock.position(key(firm.actor, s.good)).total() > s.capacity - output) return waitFor(firm, "成品仓满");
        long funds = money.account(firm.actor).available() - firm.policy.cash();
        if (funds < payroll && firm.policy.cash() > 0) return waitFor(firm, "Cash floor");
        if (funds < payroll) return waitFor(firm, "工资资金不足");
        long material = 0;
        UUID id = UUID.randomUUID();
        if ((s == MINE || s == PIT) && store.extracted(firm.district, s) + output >
                (s == MINE ? district.ore() : district.coal())) return waitFor(firm, "Deposit exhausted");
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
                long desired = Math.max(missing, firm.policy.reserve() - stock.position(key(firm.actor, good)).total());
                if (desired <= 0) continue;
                long room = FARM.capacity - occupied(firm,good);
                if (room < missing) return waitFor(firm, "Await shipment");
                boolean expensive = false;
                long remaining = Math.min(room, desired);
                for (Company supplier : sellers) {
                    if (!supplier.sector.good.equals(good) || !canTrade(supplier, firm.actor, PROCUREMENT)) continue;
                    long quantity = Math.min(available(supplier.actor, good), remaining);
                    if (quantity == 0) continue;
                    if (supplier.plan.quote() > firm.plan.ceiling()) { expensive = true; break; }
                    quantity = Math.min(quantity, (funds - required) / supplier.plan.quote());
                    if (quantity <= 0) {
                        if (missing > 0) return waitFor(firm, "采购资金不足");
                        break;
                    }
                    required = addExact(required, Math.multiplyExact(quantity, supplier.plan.quote()));
                    orders.put(supplier, quantity);
                    missing -= quantity;
                    remaining -= quantity;
                    if (remaining == 0) break;
                }
                if (missing > 0 && expensive) return waitFor(firm, s == BAKERY ? "麦价高于采购上限" : "Above limit");
                if (missing > 0) return waitFor(firm, "Missing " + good);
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
        firm.costs = new Costs(c.materials() - material, c.finished(), c.revenue(), c.cogs(), c.wages(), c.purchases(), c.loss(), c.retired());
        long now = tx.at().tick();
        store.start(new Batch(id, firm.actor, now, addExact(now, PERIOD), workers, payroll, input, material, output, firm.method));
        firm.reason("生产中");
        return workers;
    }

    private int waitFor(Company firm, String reason) {
        firm.reason(reason);
        return 0;
    }

    String purchase(Execution tx, Company farm, Company bakery, long quantity, long limit, long payroll) {
        if (farm.district != bakery.district) return "Use import";
        if (quantity <= 0 || quantity > FARM.capacity - occupied(bakery,farm.sector.good)) return "原料仓容量不足";
        if (!canTrade(farm, bakery.actor, PROCUREMENT)) return "交易权限受限";
        if (farm.plan.quote() > limit) return "麦价高于采购上限";
        if (quantity > available(farm.actor, farm.sector.good)) return "农场小麦不足";
        long amount = Math.multiplyExact(quantity, farm.plan.quote());
        if (money.account(bakery.actor).available() - bakery.policy.cash() < addExact(amount, payroll)) return "采购资金不足";
        deliver(tx, farm, bakery, quantity, amount);
        return null;
    }

    private long occupied(Company f,String good) {
        return stock.position(key(f.actor,good)).total() + (store.commercialMode() ? store.inbound(f.number,good) : 0);
    }

    boolean room(Company buyer, String good, long quantity) {
        return quantity <= FARM.capacity - occupied(buyer,good);
    }

    UUID deliver(Execution tx, Company farm, Company bakery, long quantity, long amount) {
        UUID settlement = sell(tx, farm, bakery.actor, PROCUREMENT, quantity, amount);
        expense(tx,bakery,farm.sector.good,amount);
        return settlement;
    }

    void expense(Execution tx, Company bakery, String good, long amount) {
        store.observe(bakery.number, tx.at().tick(), Operations.expense(amount, 0));
        if (good.equals(COAL)) bakery.fuelCost = addExact(bakery.fuelCost, amount);
        var c = bakery.costs;
        bakery.costs = new Costs(addExact(c.materials(), amount), c.finished(), c.revenue(), c.cogs(),
                c.wages(), addExact(c.purchases(), amount), c.loss(), c.retired());
    }

    boolean canTrade(Company seller, UUID buyer, UUID agent) {
        try {
            actors.authorize(SALES, seller.actor, Permission.TRADE_OFFER);
            actors.authorize(agent, buyer, Permission.TRADE_ACCEPT);
            return true;
        } catch (IllegalArgumentException restricted) {
            return false;
        }
    }

    private UUID sell(Execution tx, Company seller, UUID buyer, UUID agent, long quantity) {
        return sell(tx, seller, buyer, agent, quantity, Math.multiplyExact(quantity, seller.plan.quote()));
    }

    private UUID sell(Execution tx, Company seller, UUID buyer, UUID agent, long quantity, long amount) {
        String good = seller.sector.good;
        var c = seller.costs;
        if (available(seller.actor, good) < quantity) throw new IllegalArgumentException("Insufficient stock");
        long cost = allocate(c.finished(), available(seller.actor, good), quantity);
        if (seller.local()) {
            long direct = allocate(seller.rawFinished, available(seller.actor, good), quantity);
            seller.rawFinished -= direct;
            seller.dayDirect = addExact(seller.dayDirect,direct);
        }
        var offer = market.offer(tx, SALES, seller.actor, buyer, good, quantity, new Money(amount), UUID.randomUUID());
        UUID settlement = market.accept(tx, agent, buyer, offer.id(), UUID.randomUUID());
        seller.costs = new Costs(c.materials(), c.finished() - cost, addExact(c.revenue(), amount),
                addExact(c.cogs(), cost), c.wages(), c.purchases(), c.loss(), c.retired());
        store.observe(seller.number, tx.at().tick(), Operations.sale(quantity, amount, cost));
        return settlement;
    }

    // Moving average. Any fractional minor unit stays with the unsold balance.
    private long allocate(long cost, long total, long quantity) {
        return Math.multiplyExact(cost, quantity) / total;
    }

    UUID capital(Execution tx, Company seller, Company buyer, long limit) {
        if (seller.plan.quote() > money.account(buyer.actor).available() - buyer.policy.cash()) throw new IllegalArgumentException("Cash floor");
        if (seller.plan.quote() > limit) throw new IllegalArgumentException("Above limit");
        UUID id = sell(tx, seller, buyer.actor, PROCUREMENT, 1);
        stock.consume(tx, key(buyer.actor, TOOL), 1, id);
        return id;
    }

    /** Title passes at dispatch. Hold the purchased lot until its scheduled arrival. */
    void ship(Execution tx, Company seller, Company buyer, long units, long limit, UUID treasury, boolean via) {
        boolean shared=store.commercialMode() && seller.sector!=WORKS;
        var path=shared?Freight.path(seller.district,buyer.district,via,Freight.network(store)):java.util.List.<Freight.Edge>of();
        if(shared && Freight.free(path)<units) throw new IllegalArgumentException("routeFull");
        int hops = shared?path.size():distance(seller.district, buyer.district);
        long fee = Math.multiplyExact(units, hops * FREIGHT);
        long landed = Math.addExact(Math.multiplyExact(units, seller.plan.quote()), fee);
        String good = seller.sector.good;
        var target = key(buyer.actor, good);
        long incoming = seller.sector == buyer.sector ? store.active(buyer.actor).map(Batch::output).orElse(0L) : 0;
        long capacity = seller.sector == buyer.sector ? buyer.sector.capacity : FARM.capacity;
        if (landed > money.account(buyer.actor).available() - buyer.policy.cash()) throw new IllegalArgumentException("Cash floor");
        if (hops == 0 || seller.plan.quote() + hops * FREIGHT > limit
                || units > capacity - incoming - occupied(buyer,good)
                || store.cargo().stream().filter(x -> x.buyer() == buyer.number).count() >= MAX_SHIPMENTS)
            throw new IllegalArgumentException("Check landed price or capacity");
        UUID id = sell(tx, seller, buyer.actor, PROCUREMENT, units);
        money.post(tx, Accounting.Posting.FREIGHT, buyer.actor, treasury, fee, id);
        stock.reserve(tx, target, Inventory.Purpose.TRADE, id, units);

        store.ship(new Shipment(id, buyer.number, good, units, landed, addExact(tx.at().tick(), PERIOD * hops)));
        if(shared) {
            for(var edge:path) store.route(id,edge.a()+edge.b());
            tx.register(new com.bbmurloc.victoriaeconomics.time.EconomicSchedule("p20/arrival/"+id,1,Prototype.CYCLE,
                    1,id.toString(),new com.bbmurloc.victoriaeconomics.time.EconomicTime(addExact(tx.at().tick(),PERIOD*hops)),null,0,1));
        }
        tx.recordIntent("p06/ship/" + id, buyer.number + "/" + good + "/" + landed);
        if (good.equals(TOOL)) return;
        store.observe(buyer.number, tx.at().tick(), Operations.expense(landed, 0));
        var c = buyer.costs;
        buyer.costs = new Costs(c.materials(), c.finished(), c.revenue(), c.cogs(), c.wages(), addExact(c.purchases(), landed), c.loss(), c.retired());
    }

    void arrival(Execution tx,UUID shipment) {
        // The regular pulse may already have processed this lot at the same boundary.
        for(var item:store.cargo()) if(item.id().equals(shipment) && item.due()<=tx.at().tick()) {
            Company buyer=store.company(item.buyer());
            arrive(tx,buyer,item);
            store.save(buyer);
        }
    }

    private void arrive(Execution tx, Company buyer, Shipment shipment) {
        stock.release(tx, key(buyer.actor, shipment.good()), Inventory.Purpose.TRADE, shipment.id(), shipment.quantity());
        store.deliver(shipment.id(), tx.at().tick());
        var c = buyer.costs;
        long cost = shipment.landed();
        if (shipment.good().equals(TOOL)) {
            stock.consume(tx, key(buyer.actor, TOOL), 1, shipment.id());
            var machine = new Machine(store.nextMachine(), buyer.number, null, cost, 0, 100, 0, false);
            store.save(machine);
            tx.recordIntent("p12/capital/" + shipment.id(), machine.toString());
            return;
        }
        boolean finished = buyer.sector.good.equals(shipment.good());
        store.observe(buyer.number, tx.at().tick(), Operations.expense(0, finished ? shipment.quantity() : 0));
        if (!finished && shipment.good().equals(COAL)) buyer.fuelCost = addExact(buyer.fuelCost, cost);
        buyer.costs = new Costs(addExact(c.materials(), finished ? 0 : cost), addExact(c.finished(), finished ? cost : 0),
                c.revenue(), c.cogs(), c.wages(), c.purchases(), c.loss(), c.retired());
        tx.recordIntent("p06/delivery/" + shipment.id(), buyer.actor.toString());
    }

    private Demand consume(Execution tx, Local r, java.util.List<Company> sellers, Tier tier, long remaining) {
        long need = tier.need(REGIONS.get(r.district()));
        long budget = Math.min(money.account(r.residents()).available(), remaining);
        long bought = 0, spent = 0;
        for (Company seller : sellers) {
            if (seller.sector != tier.supplier || !canTrade(seller, r.residents(), HOUSEHOLDS)) continue;
            String good = seller.sector.good;
            long q = Math.min(need - bought, Math.min(available(seller.actor, good), (budget - spent) / seller.plan.quote()));
            if (q <= 0) continue;
            UUID sale = sell(tx, seller, r.residents(), HOUSEHOLDS, q);
            stock.consume(tx, key(r.residents(), good), q, sale);
            bought += q;
            spent += q * seller.plan.quote();
            if (bought == need) break;
        }
        Demand result = new Demand(r.district(), tx.at().tick(), tier, need, bought, spent, budget);
        if (sites != null) store.consume(result);
        return result;
    }


    /** Optional fallback after local clearing. Replenish only uncovered inputs, including lots already in transit. */
    private void replenish(Execution tx, Company buyer, java.util.List<Company> all, UUID treasury) {
        if (buyer.plan.reason().equals("No manager") || buyer.plan.reason().equals("At target") || buyer.plan.reason().equals("成品仓满")) return;
        int lines = buyer.number <= 2 ? 1 : (int) store.machines().stream()
                .filter(m -> m.company() == buyer.number && usable(m) && m.health() > 0).count();
        lines = buyer.policy.scale(lines, buyer.output(), stock.position(key(buyer.actor, buyer.sector.good)).total()
                + store.active(buyer.actor).map(Batch::output).orElse(0L));
        if (lines == 0) return;
        var offers = ProductionPolicy.offers(all, tx.at().tick());
        offers.sort(java.util.Comparator.comparingLong(f -> f.plan.quote() + FREIGHT * distance(f.district, buyer.district)));
        for (Sector input : Sector.values()) {
            if (!buyer.sector.needs(input.good)) continue;
            long desired = Math.max(buyer.policy.reserve(), (input == PIT ? FUEL : buyer.input()) * lines);
            long missing = desired - stock.position(key(buyer.actor, input.good)).total();
            if (missing <= 0) continue;
            if(store.commercialMode()) {
                importCheapest(tx,buyer,offers,treasury,lines,input,missing);
                continue;
            }
            for (var supplier : offers) {
                if (supplier.sector != input || !canTrade(supplier, buyer.actor, PROCUREMENT)) continue;
                long units = Math.min(missing, available(supplier.actor, input.good));
                if (units == 0) continue;
                long landed = supplier.plan.quote() + FREIGHT * distance(supplier.district, buyer.district);
                if (landed > buyer.plan.ceiling()) {
                    if (buyer.plan.reason().startsWith("Missing ")) buyer.reason("Above limit");
                    break;
                }
                if (supplier.district == buyer.district) {
                    missing -= units;
                    if (missing == 0) break;
                    continue;
                }
                long cash = money.account(buyer.actor).available() - buyer.policy.cash()
                        - Labour.rate(buyer, store.rates(buyer.district)) * buyer.workers() * lines;
                units = Math.min(units, cash / landed);
                if (units <= 0 || store.cargo().stream().filter(x -> x.buyer() == buyer.number).count() >= MAX_SHIPMENTS) break;
                ship(tx, supplier, buyer, units, buyer.plan.ceiling(), treasury,false);
                store.save(supplier);
                missing -= units;
                if (buyer.plan.reason().startsWith("Missing ")) buyer.reason("Await shipment");
                if (missing == 0) break;
            }
        }
        store.save(buyer);
    }


    UUID equipmentLot(Execution tx,Company seller,Company buyer,int units,long total) {
        UUID settlement=sell(tx,seller,buyer.actor,PROCUREMENT,units,total);
        stock.consume(tx,key(buyer.actor,TOOL),units,settlement);
        for(int i=0;i<units;i++) {
            long cost=total/units+(i<total%units?1:0);
            store.save(new Machine(store.nextMachine(),buyer.number,null,cost,0,100,0,false));
        }
        return settlement;
    }

    private record Option(Company seller,int hops) {
        long landed() { return seller.plan.quote()+FREIGHT*hops; }
    }
    private void importCheapest(Execution tx,Company buyer,java.util.List<Company> offers,UUID treasury,
                                int lines,Sector input,long missing) {
        var choices=new java.util.ArrayList<Option>();
        for(var f:offers) if(f.sector==input && canTrade(f,buyer.actor,PROCUREMENT)) {
            if(f.district==buyer.district) choices.add(new Option(f,0));
            else { choices.add(new Option(f,1)); choices.add(new Option(f,2)); }
        }
        choices.sort(java.util.Comparator.comparingLong(Option::landed).thenComparingInt(Option::hops)
                .thenComparingInt(o->o.seller.number));
        boolean congested=false;
        for(var option:choices) {
            var seller=option.seller;
            if(missing<=0 || option.landed()>buyer.plan.ceiling()) break;
            long units=Math.min(missing,available(seller.actor,input.good));
            if(units<=0) continue;
            if(option.hops==0) { missing-=units; continue; }
            boolean via=option.hops==2;
            long free=Freight.free(Freight.path(seller.district,buyer.district,via,Freight.network(store)));
            if(free==0) { congested=true; continue; }
            long cash=money.account(buyer.actor).available()-buyer.policy.cash()
                    -Labour.rate(buyer,store.rates(buyer.district))*buyer.workers()*lines;
            units=Math.min(Math.min(units,free),Math.min(cash/option.landed(),FARM.capacity-occupied(buyer,input.good)));
            if(units<=0 || store.cargo().stream().filter(x->x.buyer()==buyer.number).count()>=MAX_SHIPMENTS) break;
            ship(tx,seller,buyer,units,buyer.plan.ceiling(),treasury,via);
            store.save(seller);
            missing-=units;
            buyer.reason("Await shipment");
        }
        if(missing>0 && congested) buyer.reason("routeFull");
    }
}

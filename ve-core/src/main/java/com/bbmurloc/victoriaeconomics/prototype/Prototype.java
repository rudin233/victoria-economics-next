package com.bbmurloc.victoriaeconomics.prototype;

import com.bbmurloc.victoriaeconomics.accounting.Accounting;
import com.bbmurloc.victoriaeconomics.accounting.Accounting.Posting;
import com.bbmurloc.victoriaeconomics.actor.ActorService;
import com.bbmurloc.victoriaeconomics.actor.ActorService.*;
import com.bbmurloc.victoriaeconomics.inventory.Inventory;
import com.bbmurloc.victoriaeconomics.prototype.PrototypeRepository.*;
import com.bbmurloc.victoriaeconomics.settlement.Settlement;
import com.bbmurloc.victoriaeconomics.time.EconomicDuration;
import com.bbmurloc.victoriaeconomics.time.EconomicSchedule;
import com.bbmurloc.victoriaeconomics.time.EconomicScheduler.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static com.bbmurloc.victoriaeconomics.prototype.Scenario.*;
import static com.bbmurloc.victoriaeconomics.prototype.Scenario.Sector.*;

/** Authenticated server entry points only. Execute in one EconomicRuntime submission; amounts are minor units. */
public final class Prototype {
    public static final String CYCLE = "p01/production";
    public enum Action { START, STOP, PRICE, LIMIT, BUY, RAISE, INVEST, DIVIDEND }
    public record Market(long tick, long wallet, long residents, int employed, Region region) {}
    public record Report(Company firm, Accounting.Account cash, long wheat, long bread, Batch batch,
                         List<Share> shares, Share mine, long distributable) {}

    private final PrototypeRepository store;
    private final ActorService actors;
    private final Accounting money;
    private final Production production;
    private final boolean integrated;
    private final Negotiations talks;
    private final Research research;

    public Negotiations talks(Execution tx, UUID player) {
        require(integrated, "Unavailable");
        participant(tx, player);
        return talks;
    }

    public Research research(Execution tx, UUID player) {
        require(integrated, "Unavailable");
        participant(tx, player);
        return research;
    }

    public Prototype(PrototypeRepository store, ActorService actors, Accounting money, Inventory stock, Settlement trades) {
        this(store, actors, money, stock, trades, null);
    }

    public Prototype(PrototypeRepository store, ActorService actors, Accounting money, Inventory stock, Settlement trades,
                     java.util.function.Predicate<Site> sites) {
        this(store,actors,money,stock,trades,sites,()->City.Survey.CLOSED);
    }

    public Prototype(PrototypeRepository store, ActorService actors, Accounting money, Inventory stock, Settlement trades,
                     java.util.function.Predicate<Site> sites,java.util.function.Supplier<City.Survey> survey) {
        this.integrated = sites != null;
        this.store = store;
        this.actors = actors;
        this.money = money;
        this.production = new Production(store, actors, money, stock, trades, sites, survey);
        talks = new Negotiations(store, actors, money, production);
        research = new Research(store, actors, money);
    }

    public String bid(Execution tx, UUID player, long sale, int round, int lot, long amount, UUID request) {
        require(integrated, "Unavailable");
        return research.auction.bid(tx,player,participant(tx,player),sale,round,lot,amount,request);
    }

    public OreTrade ore(Execution tx, UUID player) {
        require(store.commercialMode(), "Unavailable");
        return new OreTrade(store,actors,money,production,player,participant(tx,player));
    }

    public Handler handler() {
        return new Handler(1, (tx, occurrence) -> {
            if (occurrence.schedule().id().startsWith("p20/arrival/")) {
                production.arrival(tx,UUID.fromString(occurrence.schedule().payload()));
                return Outcome.SUCCEEDED;
            }
            production.pulse(tx);
            if (integrated) research.pulse(tx);
            return Outcome.SUCCEEDED;
        });
    }

    /** Only the dedicated prototype adapter may pass a verified operator here. */
    public String initialize(Execution tx, UUID player, boolean operator) {
        require(operator, "仅限测试服管理员初始化");
        require(store.region().isEmpty(), "本世界已初始化，请使用 /vep status");
        UUID treasury = register(tx, Kind.PUBLIC_INSTITUTION, "treasury");
        money.bootstrap(tx, new Accounting.Bootstrap("p01/once", "p01/treasury", integrated ? supply() : SUPPLY));
        UUID residents = register(tx, Kind.POPULATION, "plain");
        grant(tx, residents, HOUSEHOLDS, Permission.TRADE_ACCEPT);
        money.post(tx, Posting.INITIAL_WEALTH, treasury, residents, WEALTH, UUID.randomUUID());
        if (integrated) {
            facilities(tx, residents, 0);
            for (int i = 1; i < REGIONS.size(); i++) {
                UUID local = register(tx, Kind.POPULATION, "region/" + i);
                grant(tx, local, HOUSEHOLDS, Permission.TRADE_ACCEPT);
                money.post(tx, Posting.INITIAL_WEALTH, treasury, local, REGIONS.get(i).wealth(), UUID.randomUUID());
                facilities(tx, local, i);
                store.save(new Local(i, local, 0, 0, 0));
            }
        }
        UUID founder = integrated ? enroll(tx, player, treasury) : fundPlayer(tx, player, treasury);
        for (var s : DEMO) {
            UUID firm = register(tx, Kind.ENTERPRISE, s.name());
            grant(tx, firm, player, Permission.MANAGE_PRODUCTION);
            grant(tx, firm, player, Permission.ISSUE_SHARES);
            grant(tx, firm, player, Permission.DISTRIBUTE_PROFIT);
            grant(tx, firm, SALES, Permission.TRADE_OFFER);
            if (s == BAKERY) grant(tx, firm, PROCUREMENT, Permission.TRADE_ACCEPT);
            store.save(new Company(s, firm, s.asset, new Plan(false, s.quote, FARM.quote, false, "已停产"),
                    new Costs(0, 0, 0, 0, 0, 0)));
            subscribe(tx, founder, firm, FOUNDER_UNITS);
        }
        store.save(new Region(player, null, false, treasury, residents, tx.at().tick(), 0, 0, 0));
        if (integrated) research.initialize(tx);
        tx.register(new EconomicSchedule(CYCLE, 1, CYCLE, 1, "plain", tx.at(), new EconomicDuration(PERIOD), 1, 1));
        tx.recordIntent("p01/init", (integrated ? "Scenario22/" : "Scenario01/") + player + "/" + treasury + "/" + (integrated ? supply() : SUPPLY));
        return "平原区已初始化。两企各投入 200.00，个人余 600.00。用 /vep farm start 启动农场。";
    }

    private UUID register(Execution tx, Kind kind, String name) {
        UUID actor = actors.register(tx, SystemUse.REGISTRATION, kind, "p01/" + name,
                integrated ? "isolated-prototype-0.22" : "isolated-prototype-0.1", UUID.randomUUID()).id();
        money.openOrganization(actor);
        return actor;
    }

    private void grant(Execution tx, UUID actor, UUID executor, Permission right) {
        actors.grant(tx, SystemUse.AUTHORITY_ADMINISTRATION, actor, executor, right, "p01/" + right, UUID.randomUUID());
    }

    private UUID fundPlayer(Execution tx, UUID player, UUID treasury) {
        UUID owner = personal(tx, player);
        money.open(tx, player, owner, UUID.randomUUID());
        money.post(tx, Posting.SCENARIO_GRANT, treasury, owner, PLAYER, UUID.randomUUID());
        return owner;
    }

    private UUID personal(Execution tx, UUID player) {
        require(!player.equals(SALES) && !player.equals(PROCUREMENT) && !player.equals(HOUSEHOLDS), "无效玩家");
        UUID request = UUID.nameUUIDFromBytes(("p01/personal/" + player).getBytes(StandardCharsets.UTF_8));
        return actors.personal(tx, player, request).id();
    }

    private Region region() {
        return store.region().orElseThrow(() -> new IllegalArgumentException("请服主先执行 /vep init"));
    }

    public String invite(Execution tx, UUID player, UUID invited) {
        var r = region();
        if (integrated) return "测试玩家登录后可直接使用 /vep ui，无需定向邀请";
        require(player.equals(r.founder()) && !player.equals(invited) && r.invited() == null, "仅创始人可指定一名其他投资者");
        actors.requireActive(personal(tx, player));
        store.save(new Region(player, invited, false, r.treasury(), r.residents(), r.tick(), r.income(), r.purchased(), r.spending()));
        tx.recordIntent("p01/invite", "Invite/" + player + "/" + invited);
        return "已锁定第二位投资者，请对方执行 /vep join";
    }

    public String join(Execution tx, UUID player) {
        var r = region();
        if (integrated) return "Joined " + participant(tx, player);
        require(player.equals(r.invited()), "需要创始人邀请");
        return tx.once("p01/partner", () -> {
            fundPlayer(tx, player, r.treasury());
            store.save(new Region(r.founder(), player, true, r.treasury(), r.residents(), r.tick(),
                    r.income(), r.purchased(), r.spending()));
            tx.recordIntent("p01/join", "Partner/" + player);
            return "已加入，测试出资额度一次性到账 1000.00（重复执行不再发放）";
        });
    }

    private UUID enroll(Execution tx, UUID player, UUID treasury) {
        return UUID.fromString(tx.once("p06/participant/" + player, () -> {
            require(store.grants() < PLAYERS, "All initial grants claimed");
            var id = fundPlayer(tx, player, treasury);
            tx.recordIntent("p06/enroll/" + player, "Grant/" + id + "/" + PLAYER);
            return id.toString();
        }));
    }

    public boolean login(Execution tx, UUID player) {
        if (!integrated || store.region().isEmpty()) return false;
        participant(tx, player);
        return true;
    }

    private UUID participant(Execution tx, UUID player) {
        var r = region();
        if (integrated) {
            UUID owner = enroll(tx, player, r.treasury());
            actors.requireActive(owner);
            money.query(player, owner);
            return owner;
        }
        require(player.equals(r.founder()) || player.equals(r.invited()), "仅限本场景的参与者");
        UUID owner = personal(tx, player);
        // Invitation alone is not a claim on the public budget.
        if (player.equals(r.invited())) require(r.joined(), "请先 /vep join");
        money.query(player, owner);
        return owner;
    }

    public Market market(Execution tx, UUID player) {
        var r = region();
        return new Market(tx.at().tick(), money.account(participant(tx, player)).available(),
                money.account(r.residents()).available(), production.employed(), r);
    }

    public Report report(Execution tx, UUID player, Sector sector) {
        return report(tx, player, sector.ordinal() + 1);
    }

    public Report report(Execution tx, UUID player, int number) {
        UUID owner = participant(tx, player);
        Company firm = store.company(number);
        var shares = store.shares(firm.actor);
        return new Report(firm, money.account(firm.actor), production.available(firm.actor, WHEAT),
                production.available(firm.actor, BREAD), store.active(firm.actor).orElse(null), shares,
                shares.stream().filter(s -> s.owner().equals(owner)).findFirst().orElse(new Share(owner, 0, 0, 0)),
                distributable(firm, shares));
    }

    /** Same caller, operation and request replay the committed receipt. Changed terms are rejected. */
    public String act(Execution tx, UUID player, Sector sector, Action action, long value, UUID request) {
        return act(tx, player, sector.ordinal() + 1, action, value, request);
    }

    public String act(Execution tx, UUID player, int number, Action action, long value, UUID request) {
        UUID owner = participant(tx, player);
        actors.requireActive(owner);
        Company f = commercial(number);
        actors.requireActive(f.actor);
        if (integrated && (action == Action.RAISE || action == Action.DIVIDEND))
            return govern(tx, player, number, Governance.Motion.valueOf(action.name()), value, null, request);
        if (action != Action.INVEST) {
            var permission = switch (action) {
                case DIVIDEND -> Permission.DISTRIBUTE_PROFIT;
                case RAISE -> Permission.ISSUE_SHARES;
                default -> Permission.MANAGE_PRODUCTION;
            };
            actors.authorize(player, f.actor, permission);
        }
        return ActorService.playerRequest(player, request).apply(tx, "p01/" + action, () -> {
            String result = execute(tx, f, owner, action, value);
            store.save(f);
            tx.recordIntent("p01/action/" + player + "/" + action + "/" + request, action + "/" + player + "/" + number + "/" + value + "/" + request);
            return f.sector.label + " · " + result;
        }, number, value);
    }

    private String execute(Execution tx, Company f, UUID owner, Action action, long value) {
        Plan p = f.plan;
        switch (action) {
            case START, STOP -> {
                boolean run = action == Action.START;
                require(!run || !store.commercialMode() || f.sector != MINE && f.sector != PIT,"physicalOnly");
                boolean active = store.active(f.actor).isPresent();
                String status = run ? (active ? "生产中" : "下个周期尝试开工") : (active ? "本批完成后停产" : "已停产");
                f.plan = new Plan(run, p.quote(), p.ceiling(), p.offering(), status);
                return status;
            }
            case PRICE, LIMIT -> {
                require(value > 0 && value <= MAX_QUOTE, "单价范围 0.01～1000.00");
                boolean price = action == Action.PRICE;
                require(price || f.sector.input > 0, "No input recipe");
                f.plan = new Plan(p.running(), price ? value : p.quote(), price ? p.ceiling() : value, p.offering(), p.reason());
                return (price ? "新报价 " : "自动采购限价 ") + coins(value);
            }
            case BUY -> {
                require(f.sector == BAKERY && value > 0, "仅面包厂可指定本次小麦最高单价");
                var farm = store.company(FARM);
                var failure = production.purchase(tx, farm, f, BAKERY.input, value, 0);
                require(failure == null, failure);
                store.save(farm);
                return "购入小麦 " + BAKERY.input + "，实付 " + coins(farm.plan.quote() * BAKERY.input);
            }
            case RAISE -> {
                var shares = store.shares(f.actor);
                require((integrated || shares.size() == 1 && shares.getFirst().owner().equals(owner)) && !p.offering(), "本轮已发起或已完成");
                if (integrated) f.round = Math.incrementExact(f.round);
                f.plan = new Plan(p.running(), p.quote(), p.ceiling(), true, p.reason());
                if (integrated) return "Round " + f.round + " · " + NEW_UNITS + " × " + coins(ISSUE_PRICE);
                return "定向增发 " + NEW_UNITS + " 股，每股 " + coins(ISSUE_PRICE) + "，仅限受邀者整笔认购";
            }
            case INVEST -> {
                var register = store.shares(f.actor);
                require(p.offering() && (integrated || register.stream().noneMatch(s -> s.owner().equals(owner))),
                        "没有可认购的定向发行");
                subscribe(tx, owner, f.actor, NEW_UNITS);
                f.plan = new Plan(p.running(), p.quote(), p.ceiling(), false, p.reason());
                return "认购成功，持股 " + NEW_UNITS + "，实付 " + coins(NEW_UNITS * ISSUE_PRICE);
            }
            case DIVIDEND -> {
                var shares = store.shares(f.actor);
                long total = Math.multiplyExact(value, shares.stream().mapToLong(Share::units).sum());
                require(value > 0 && total <= distributable(f, shares), "分红超过可分配收益或可用现金");
                UUID basis = UUID.randomUUID();
                for (var s : shares) {
                    if (s.units() == 0) continue;
                    long amount = Math.multiplyExact(value, s.units());
                    money.post(tx, Posting.DIVIDEND, f.actor, s.owner(), amount, basis);
                    store.distribute(f.actor, s.owner(), amount);
                }
                return "每股 " + coins(value) + "，合计分红 " + coins(total);
            }
            default -> throw new IllegalArgumentException("未知操作");
        }
    }

    private void subscribe(Execution tx, UUID owner, UUID company, int units) {
        long amount = Math.multiplyExact(ISSUE_PRICE, units);
        money.post(tx, Posting.SUBSCRIPTION, owner, company, amount, UUID.randomUUID());
        store.issue(tx, company, new Share(owner, units, amount, 0));
    }

    private long distributable(Company f, List<Share> shares) {
        long paid = shares.stream().mapToLong(Share::dividends).sum();
        long principal = shares.stream().mapToLong(Share::capital).sum();
        long excessCash = money.account(f.actor).available() - principal;
        return Math.max(0, Math.min(f.costs.profit() - paid, excessCash));
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalArgumentException(message);
    }

    public static String coins(long amount) { return BigDecimal.valueOf(amount, 2).toPlainString(); }

    public List<Company> companies() { return store.companies(); }
    public List<Machine> machines() { return store.machines(); }

    public int found(Execution tx, UUID player, String name, Sector sector, int units, int district, UUID request) {
        require(integrated && name.matches("[\\p{L}0-9_-]{1,14}") && units > 0
                && units <= CAPITAL_LIMIT / ISSUE_PRICE && district >= 0 && district < REGIONS.size(), "Name, region or units");
        UUID owner = participant(tx, player);
        return Integer.parseInt(ActorService.playerRequest(player, request).apply(tx, "p06/found", () -> {
            var all = store.companies();
            int count = (int) all.stream().filter(x -> !x.local()).count();
            require(count < FIRMS && all.stream().noneMatch(f -> f.name.equalsIgnoreCase(name)), "Name or capacity");
            int number = count + 1;
            UUID actor = register(tx, Kind.ENTERPRISE, "firm/" + number);
            grant(tx, actor, player, Permission.MANAGE_PRODUCTION);
            grant(tx, actor, player, Permission.ISSUE_SHARES);
            grant(tx, actor, player, Permission.DISTRIBUTE_PROFIT);
            grant(tx, actor, SALES, Permission.TRADE_OFFER);
            grant(tx, actor, PROCUREMENT, Permission.TRADE_ACCEPT);
            store.save(new Company(sector, actor, "line/" + number,
                    new Plan(false, sector.quote, sector == BAKERY ? FARM.quote : INDUSTRIAL_LIMIT, false, "Off"),
                    new Costs(0, 0, 0, 0, 0, 0), number, name, district));
            subscribe(tx, owner, actor, units);
            tx.recordIntent("p06/found/" + actor, player + "/" + units + "/" + name);
            return Integer.toString(number);
        }, name, sector, units, district));
    }

    public enum Plant { KIT, INSTALL, REMOVE, RETIRE }

    public String equipment(Execution tx, UUID player, int number, Plant op, int id, Site site, UUID request) {
        require(integrated && number > 2, "Select your own firm");
        participant(tx, player);
        Company f = commercial(number);
        actors.authorize(player, f.actor, Permission.MANAGE_PRODUCTION);
        return ActorService.playerRequest(player, request).apply(tx, "p06/equipment", () -> {
            var all = store.machines();
            Machine next;
            if (op == Plant.KIT) {
                require(store.publicKits() < KIT_POOL && store.hasSlot(number),
                        "No kits or slots left");
                require(money.account(f.actor).available() - f.policy.cash() >= KIT_COST, "Cash floor");
                UUID basis = UUID.randomUUID();
                money.post(tx, Posting.EQUIPMENT, f.actor, region().treasury(), KIT_COST, basis);
                next = new Machine(store.nextMachine(), number, null, KIT_COST, 0, 100, 0, false);
            } else {
                Machine m = all.stream().filter(x -> x.company() == number && x.id() == id).findFirst()
                        .orElseThrow(() -> new IllegalArgumentException("Not your kit"));
                require(!m.working() && store.arrival(id) <= tx.at().tick(), "In use");
                if (op == Plant.RETIRE) {
                    require(m.site() == null && site == null, "Remove first");
                    store.retire(id, tx.at().tick(), player);
                    f.costs = f.costs.writeOff(0, 0, m.cost());
                    store.observe(number, tx.at().tick(), new Operations(0,0,0,0,0,0,0,0,0,0,m.cost()));
                    store.save(f);
                    tx.recordIntent("p12/retire/" + id, player + "/" + m);
                    return "#" + id;
                }
                if (op == Plant.INSTALL) {
                    require(m.health() > 0, "Check site");
                    require(site != null && site.type() == f.sector && district(site.x(), site.z()) == f.district && production.valid(site) && production.permits(number,site)
                            && all.stream().noneMatch(x -> site.equals(x.site())), "Check marker and space");
                    require(m.site() == null, "Remove first");
                } else require(m.site() != null && site == null, "Not installed");
                next = new Machine(id, number, site, m.cost(), m.idle(), m.health(), m.credit(), m.working());
            }
            store.save(next);
            tx.recordIntent("p06/plant/" + tx.sequence(), op + "/" + player + "/" + next);
            return "#" + next.id();
        }, number, op, id, String.valueOf(site));
    }

    public long walletHeld(Execution tx, UUID player) {
        return money.query(player, participant(tx, player)).reserved();
    }

    public long available(Company company, String good) { return production.available(company.actor, good); }
    public List<Sale> history(int district, String good, int limit) { return store.history(district, good, limit); }

    public String order(Execution tx, UUID player, int number, int supplier, int quantity, long limit, UUID request) {
        return order(tx,player,number,supplier,quantity,limit,false,request);
    }

    public List<Freight.Edge> network() { return Freight.network(store); }

    public String order(Execution tx, UUID player, int number, int supplier, int quantity, long limit, boolean via, UUID request) {
        participant(tx,player);
        require(number != supplier && quantity > 0 && limit > 0 && limit <= MAX_QUOTE, "Order terms");
        Company buyer = commercial(number);
        Company seller = store.company(supplier);
        require(!via || store.commercialMode() && buyer.district!=seller.district && seller.sector!=WORKS,"Order terms");
        actors.authorize(player, buyer.actor, Permission.MANAGE_PRODUCTION);
        return ActorService.playerRequest(player, request).apply(tx, "p06/order", () -> {
            if (seller.sector == WORKS) {
                require(quantity == 1 && number > 2 && buyer.sector != WORKS, "One machine per order");
                require(store.hasSlot(number), "No machine slot");
            }
            if (seller.district != buyer.district) {
                require(buyer.sector.needs(seller.sector.good) || seller.sector == WORKS || buyer.sector == seller.sector,
                        "Import inputs or bread");
                production.ship(tx, seller, buyer, quantity, limit, region().treasury(),via);
            } else if (seller.sector == WORKS) {
                UUID id = production.capital(tx, seller, buyer, limit);
                store.save(new Machine(store.nextMachine(), number, null, seller.plan.quote(), 0, 100, 0, false));
                tx.recordIntent("p06/capital/" + id, buyer.actor + "/" + seller.actor);
            } else {
                require(buyer.sector.needs(seller.sector.good), "Wrong material");
                String error = production.purchase(tx, seller, buyer, quantity, limit, 0);
                require(error == null, error);
            }
            store.save(seller);
            store.save(buyer);
            return "Filled";
        }, number, supplier, quantity, limit,via);
    }

    public record Indicators(Local local, int employed, long savings, long ore, long coal) {}
    public List<Indicators> indicators() {
        var r = region();
        var areas = new java.util.ArrayList<Local>();
        areas.add(new Local(0, r.residents(), r.income(), r.purchased(), r.spending()));
        areas.addAll(store.locals());
        return areas.stream().map(l -> {
            int id = l.district();
            var def = REGIONS.get(id);
            return new Indicators(l, production.employed(id), money.account(l.residents()).available(),
                    def.ore() - store.extracted(id, MINE), def.coal() - store.extracted(id, PIT));
        }).toList();
    }
    public List<Shipment> cargo() { return store.cargo(); }

    public List<Order> book(Company f) { return store.book(f.actor); }
    public List<Fill> fills(Company f) { return store.fills(f.actor); }
    public List<Governance.Proposal> proposals(int number) { return store.proposals(number); }
    public long weight(long proposal, UUID owner) { return store.weight(proposal, owner); }
    public UUID manager(Company f) { return new Governance(store, actors).manager(f.actor); }

    public String govern(Execution tx, UUID player, int number, Governance.Motion motion, long value,
                         UUID target, UUID request) {
        require(integrated, "Unavailable");
        UUID owner = participant(tx, player);
        Company f = commercial(number);
        actors.requireActive(f.actor);
        return ActorService.playerRequest(player, request).apply(tx, "p12/govern", () -> {
            if (motion == Governance.Motion.APPOINT) {
                require(target != null, "Choose online player");
                actors.requireActive(personal(tx, target));
                money.query(target, personal(tx, target));
            } else require(target == null, "Order terms");
            if (motion == Governance.Motion.DIVIDEND)
                require(Math.multiplyExact(value, store.shares(f.actor).stream().mapToLong(Share::units).sum())
                        <= distributable(f, store.shares(f.actor)), "分红超过可分配收益或可用现金");
            return new Governance(store, actors).submit(tx, f, player, owner, motion, value, target,
                    proposal -> execute(tx, f, owner, Action.valueOf(proposal.motion().name()), proposal.value()));
        }, number, motion, value, String.valueOf(target));
    }
    public List<Share> register(Company f) { return store.shares(f.actor); }

    public String exchange(Execution tx, UUID player, int number, Exchange.Command command,
                           long quantity, long price, UUID recipient, UUID request) {
        require(integrated, "Unavailable");
        UUID owner = participant(tx, player);
        Company firm = commercial(number);
        if (command != Exchange.Command.CANCEL) actors.requireActive(firm.actor);
        if (command == Exchange.Command.LIST || command == Exchange.Command.APPROVE)
            return govern(tx, player, number, Governance.Motion.valueOf(command.name()), quantity, null, request);
        return ActorService.playerRequest(player, request).apply(tx, "p06/exchange", () -> {
            UUID target = null;
            if (command == Exchange.Command.GIVE) {
                require(recipient != null, "Choose online player");
                target = personal(tx, recipient);
                money.query(recipient, target);
                actors.requireActive(target);
            }
            new Exchange(store, money).execute(tx, firm, owner, command, quantity, price, target);
            tx.recordIntent("p06/exchange/" + tx.sequence(), command + "/" + firm.actor + "/" + owner
                    + "/" + quantity + "/" + price + "/" + target);
            return "OK";
        }, number, command, quantity, price, String.valueOf(recipient));
    }

    public Operations operations(int company, long day) { return store.operations(company, day); }


    public String configure(Execution tx, UUID player, int number, ProductionPolicy.Setting setting, long value, UUID request) {
        require(integrated, "Unavailable");
        participant(tx, player);
        var f = commercial(number);
        actors.authorize(player, f.actor, Permission.MANAGE_PRODUCTION);
        return ActorService.playerRequest(player, request).apply(tx, "p12/plan", () -> {
            f.policy = f.policy.change(setting, value, f.sector);
            store.save(f);
            tx.recordIntent("p12/plan/" + tx.sequence(), player + "/" + number + "/" + f.policy);
            return "OK";
        }, number, setting, value);
    }


    public List<Demand> demand() { return store.demand(region().tick()); }


    public long arrival(int machine) { return store.arrival(machine); }
    public long sales(int district, String good, long since) { return store.sales(district, good, since); }

    public String relocate(Execution tx, UUID player, int source, int destination, int id, UUID request) {
        UUID owner = participant(tx, player);
        Company from = commercial(source), to = commercial(destination);
        int hops = distance(from.district, to.district);
        require(integrated && source > 2 && destination > 2 && hops > 0 && from.sector == to.sector, "Relocation terms");
        for (Company f : List.of(from, to)) {
            actors.authorize(player, f.actor, Permission.MANAGE_PRODUCTION);
            require(store.shares(f.actor).stream().noneMatch(s -> s.units() > 0 && !s.owner().equals(owner)), "Relocation terms");
        }
        return ActorService.playerRequest(player, request).apply(tx, "p12/move", () -> {
            Machine m = store.machines().stream().filter(x -> x.id() == id && x.company() == source).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("Not your kit"));
            long now = tx.at().tick(), fee = MACHINE_LOAD * FREIGHT * hops;
            require(!m.working() && m.site() == null && m.health() > 0 && store.arrival(id) <= now, "In use");
            require(store.hasSlot(destination), "No machine slot");
            require(money.account(to.actor).available() - to.policy.cash() >= m.cost() + fee, "Cash floor");
            UUID basis = UUID.randomUUID();
            money.post(tx, Posting.USED_EQUIPMENT, to.actor, from.actor, m.cost(), basis);
            money.post(tx, Posting.FREIGHT, to.actor, region().treasury(), fee, basis);
            var k = to.costs;
            to.costs = new Costs(k.materials(), k.finished(), k.revenue(), k.cogs(), k.wages(),
                    k.purchases() + fee, k.loss() + fee, k.retired());
            store.save(to);
            store.observe(destination, now, new Operations(0,0,0,0,0,-fee,0,0,0,0,fee));
            store.move(id, source, destination, now, Math.addExact(now, PERIOD * hops), basis);
            tx.recordIntent("p12/move/" + basis, player + "/" + m + "/" + destination + "/" + fee);
            return "OK";
        }, source, destination, id);
    }


    public Rates rates(int district) { return store.rates(district); }
    public long rate(Company f) { return Labour.rate(f, rates(f.district)); }

    public String wage(Execution tx, UUID player, int number, int level, UUID request) {
        require(integrated && level >= 1 && level <= Wage.values().length, "Wage tier 1-5");
        participant(tx,player);
        Company f = commercial(number);
        actors.authorize(player,f.actor,Permission.MANAGE_PRODUCTION);
        return ActorService.playerRequest(player,request).apply(tx,"p16/wage",() -> {
            f.wage = Wage.values()[level-1];
            store.save(f);
            tx.recordIntent("p16/wage/" + tx.sequence(),player + "/" + number + "/" + level);
            return "#" + number + " · " + level + " · " + coins(rate(f));
        },number,level);
    }


    private Company commercial(int number) {
        require(number >= 1 && number <= FIRMS, "Residents only");
        return store.company(number);
    }

    private void facilities(Execution tx, UUID owner, int district) {
        long capital = REGIONS.get(district).wealth() * LOCAL_PERCENT / 100;
        for (var sector : DEMO) {
            int number = LOCAL_START + district * 2 + sector.ordinal();
            UUID actor = register(tx, Kind.ENTERPRISE, "resident/" + number);
            grant(tx,actor,SALES,Permission.TRADE_OFFER);
            if (sector == BAKERY) grant(tx,actor,PROCUREMENT,Permission.TRADE_ACCEPT);
            var f = new Company(sector,actor,"resident/" + number,
                    new Plan(true,sector == FARM ? FARM_PRICE : BREAD_PRICE,FARM_PRICE,false,"下个周期尝试开工"),
                    new Costs(0,0,0,0,0,0),number,"R" + district + "·" + sector.label,district);
            f.localRate = sector == FARM ? FARM_RATE : BAKERY_RATE;
            f.policy = new ProductionPolicy(ProductionPolicy.Mode.TARGET,1,2 * f.output(),0,0,false);
            store.save(f);
            money.post(tx,Posting.LOCAL_CAPITAL,owner,actor,capital,actor);
            store.issue(tx,actor,new Share(owner,100,capital,0));
            tx.recordIntent("p16/local/" + number,owner + "/" + actor + "/" + capital);
        }
    }


    public int localEmployment(int district) {
        return store.companies().stream().filter(f -> f.local() && f.district == district)
                .mapToInt(f -> store.active(f.actor).map(Batch::workers).orElse(0)).sum();
    }


    public Projects projects(Execution tx,UUID player) {
        require(store.commercialMode(),"Unavailable");
        participant(tx,player);
        return new Projects(store,production,money,actors,player);
    }

    public Industry industry(Execution tx,UUID player) {
        require(store.commercialMode(),"Unavailable");
        participant(tx,player);
        return new Industry(store,actors,player);
    }

    public City city(Execution tx,UUID player) {
        require(store.commercialMode(),"Unavailable");
        return new City(store,actors,money,player,participant(tx,player),production.survey);
    }
    public List<City.Lot> titles() { return City.lots(store); }
}

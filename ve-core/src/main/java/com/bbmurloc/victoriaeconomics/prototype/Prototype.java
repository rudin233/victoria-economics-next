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

    public Prototype(PrototypeRepository store, ActorService actors, Accounting money, Inventory stock, Settlement trades) {
        this.store = store;
        this.actors = actors;
        this.money = money;
        this.production = new Production(store, actors, money, stock, trades);
    }

    public Handler handler() {
        return new Handler(1, (tx, occurrence) -> {
            production.pulse(tx);
            return Outcome.SUCCEEDED;
        });
    }

    /** Only the dedicated prototype adapter may pass a verified operator here. */
    public String initialize(Execution tx, UUID player, boolean operator) {
        require(operator, "仅限测试服管理员初始化");
        require(store.region().isEmpty(), "本世界已初始化，请使用 /vep status");
        UUID treasury = register(tx, Kind.PUBLIC_INSTITUTION, "treasury");
        money.bootstrap(tx, new Accounting.Bootstrap("p01/once", "p01/treasury", SUPPLY));
        UUID residents = register(tx, Kind.POPULATION, "plain");
        grant(tx, residents, HOUSEHOLDS, Permission.TRADE_ACCEPT);
        money.post(tx, Posting.INITIAL_WEALTH, treasury, residents, WEALTH, UUID.randomUUID());
        UUID founder = fundPlayer(tx, player, treasury);
        for (var s : Sector.values()) {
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
        tx.register(new EconomicSchedule(CYCLE, 1, CYCLE, 1, "plain", tx.at(), new EconomicDuration(PERIOD), 1, 1));
        tx.recordIntent("p01/init", "Scenario01/" + player + "/" + treasury + "/" + SUPPLY);
        return "平原区已初始化。两企各投入 200.00，个人余 600.00。用 /vep farm start 启动农场。";
    }

    private UUID register(Execution tx, Kind kind, String name) {
        UUID actor = actors.register(tx, SystemUse.REGISTRATION, kind, "p01/" + name,
                "isolated-prototype-0.1", UUID.randomUUID()).id();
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
        require(player.equals(r.founder()) && !player.equals(invited) && r.invited() == null, "仅创始人可指定一名其他投资者");
        actors.requireActive(personal(tx, player));
        store.save(new Region(player, invited, false, r.treasury(), r.residents(), r.tick(), r.income(), r.purchased(), r.spending()));
        tx.recordIntent("p01/invite", "Invite/" + player + "/" + invited);
        return "已锁定第二位投资者，请对方执行 /vep join";
    }

    public String join(Execution tx, UUID player) {
        var r = region();
        require(player.equals(r.invited()), "需要创始人邀请");
        return tx.once("p01/partner", () -> {
            fundPlayer(tx, player, r.treasury());
            store.save(new Region(r.founder(), player, true, r.treasury(), r.residents(), r.tick(),
                    r.income(), r.purchased(), r.spending()));
            tx.recordIntent("p01/join", "Partner/" + player);
            return "已加入，测试出资额度一次性到账 1000.00（重复执行不再发放）";
        });
    }

    private UUID participant(Execution tx, UUID player) {
        var r = region();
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
        UUID owner = participant(tx, player);
        Company firm = store.company(sector);
        var shares = store.shares(firm.actor);
        return new Report(firm, money.account(firm.actor), production.available(firm.actor, WHEAT),
                production.available(firm.actor, BREAD), store.active(firm.actor).orElse(null), shares,
                shares.stream().filter(s -> s.owner().equals(owner)).findFirst().orElse(new Share(owner, 0, 0, 0)),
                distributable(firm, shares));
    }

    /** Same caller, operation and request replay the committed receipt. Changed terms are rejected. */
    public String act(Execution tx, UUID player, Sector sector, Action action, long value, UUID request) {
        UUID owner = participant(tx, player);
        actors.requireActive(owner);
        Company f = store.company(sector);
        actors.requireActive(f.actor);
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
            tx.recordIntent("p01/action/" + player + "/" + action + "/" + request, action + "/" + player + "/" + sector + "/" + value + "/" + request);
            return f.sector.label + " · " + result;
        }, sector, value);
    }

    private String execute(Execution tx, Company f, UUID owner, Action action, long value) {
        Plan p = f.plan;
        switch (action) {
            case START, STOP -> {
                boolean run = action == Action.START;
                boolean active = store.active(f.actor).isPresent();
                String status = run ? (active ? "生产中" : "下个周期尝试开工") : (active ? "本批完成后停产" : "已停产");
                f.plan = new Plan(run, p.quote(), p.ceiling(), p.offering(), status);
                return status;
            }
            case PRICE, LIMIT -> {
                require(value > 0 && value <= MAX_QUOTE, "单价范围 0.01～1000.00");
                boolean price = action == Action.PRICE;
                require(price || f.sector == BAKERY, "仅面包厂采购小麦");
                f.plan = new Plan(p.running(), price ? value : p.quote(), price ? p.ceiling() : value, p.offering(), p.reason());
                return (price ? "新报价 " : "小麦自动采购限价 ") + coins(value);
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
                require(shares.size() == 1 && shares.getFirst().owner().equals(owner) && !p.offering(), "本轮已发起或已完成");
                f.plan = new Plan(p.running(), p.quote(), p.ceiling(), true, p.reason());
                return "定向增发 " + NEW_UNITS + " 股，每股 " + coins(ISSUE_PRICE) + "，仅限受邀者整笔认购";
            }
            case INVEST -> {
                require(p.offering() && store.shares(f.actor).stream().noneMatch(s -> s.owner().equals(owner)),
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
}

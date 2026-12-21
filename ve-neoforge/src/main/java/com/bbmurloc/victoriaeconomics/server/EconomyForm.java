package com.bbmurloc.victoriaeconomics.server;

import com.bbmurloc.victoriaeconomics.accounting.Money;
import com.bbmurloc.victoriaeconomics.prototype.Exchange;
import com.bbmurloc.victoriaeconomics.prototype.Prototype;
import com.bbmurloc.victoriaeconomics.prototype.PrototypeRepository.*;
import com.bbmurloc.victoriaeconomics.time.EconomicScheduler.Execution;
import java.util.UUID;

import static com.bbmurloc.victoriaeconomics.prototype.Prototype.coins;
import static com.bbmurloc.victoriaeconomics.prototype.Scenario.*;

/** Wire format adapter. Only the server supplies identity, placement, district and gift recipient. */
final class EconomyForm {
    private EconomyForm() {}

    static String success(String dashboard) {
        return "ok|\n" + dashboard;
    }

    static String apply(Prototype game, Execution tx, UUID player, String form,
                                Site site, int district, UUID recipient) {
        String[] a = form.split("\\|", -1);
        if (a.length != 6 || !a[1].matches("[0-9]{1,2}")) throw new IllegalArgumentException("Firm #");
        int number = Integer.parseInt(a[1]);
        UUID request = UUID.fromString(a[5]);
        if (a[0].startsWith("R:") || a[0].startsWith("T:")) {
            try {
                return MultiplayerForm.apply(game,tx,player,a,number,request);
            } catch (IndexOutOfBoundsException malformed) {
                throw new IllegalArgumentException("Order terms",malformed);
            }
        }
        switch (a[0]) {
            case "MINIMUM", "LOW", "STANDARD", "HIGH", "TOP" ->
                    game.wage(tx,player,number,Wage.valueOf(a[0]).ordinal()+1,request);
            case "refresh" -> {}
            case "REJECT", "APPOINT", "DISMISS", "APPROVE" -> game.govern(tx, player, number,
                    com.bbmurloc.victoriaeconomics.prototype.Governance.Motion.valueOf(a[0]),
                    a[0].equals("APPROVE") || a[0].equals("REJECT") ? Long.parseLong(a[3]) : 0, recipient, request);
            case "LIST", "BID", "ASK", "CANCEL", "GIVE" -> {
                var command = Exchange.Command.valueOf(a[0]);
                long units = switch (command) {
                    case LIST -> 0;
                    default -> Long.parseLong(a[3]);
                };
                long price = command == Exchange.Command.BID || command == Exchange.Command.ASK
                        ? Money.parse(a[2]).minor() : 0;
                game.exchange(tx, player, number, command, units, price, recipient, request);
            }
            case "MOVE" -> game.relocate(tx, player, number, Integer.parseInt(a[4]), Integer.parseInt(a[3]), request);
            case "LOCAL", "IMPORT", "FULL", "CAPPED", "TARGET", "BUFFER", "FLOOR" -> game.configure(tx, player, number,
                    com.bbmurloc.victoriaeconomics.prototype.ProductionPolicy.Setting.valueOf(a[0]),
                    switch (a[0]) {
                        case "FULL", "LOCAL", "IMPORT" -> 0;
                        case "FLOOR" -> Money.parse(a[2]).minor();
                        default -> Long.parseLong(a[3]);
                    }, request);
            case "ORDER" -> game.order(tx, player, number, Integer.parseInt(a[4]), Integer.parseInt(a[3]), Money.parse(a[2]).minor(), request);
            case "FARM", "BAKERY", "MINE", "PIT", "MILL", "WORKS" -> number = game.found(tx, player, a[4], Sector.valueOf(a[0]),
                    Integer.parseInt(a[3]), district, request);
            case "KIT" -> game.equipment(tx, player, number, Prototype.Plant.KIT, 0, null, request);
            case "INSTALL", "REMOVE", "RETIRE" -> game.equipment(tx, player, number,
                    Prototype.Plant.valueOf(a[0]), Integer.parseInt(a[3]), site, request);
            default -> {
                var action = Prototype.Action.valueOf(a[0]);
                long amount = switch (action) {
                    case BUY, LIMIT, PRICE, DIVIDEND -> Money.parse(a[2]).minor();
                    default -> 0;
                };
                game.act(tx, player, number, action, amount, request);
            }
        }
        return dashboard(game, tx, player, number, district);
    }

    private static String dashboard(Prototype game, Execution tx, UUID player, int number, int district) {
        var m = game.market(tx, player);
        var r = game.report(tx, player, number);
        var f = r.firm();
        var c = f.costs();
        if (f.local()) {
            var out = new StringBuilder("*|" + f.sector + "|#" + number + " " + f.name + "\n*|resident|100%");
            out.append("\n*|efficiency|50%").append("\n*|plan|").append(f.plan().reason())
                    .append("\n*|employment|").append(r.batch() == null ? 0 : r.batch().workers()).append(" / ").append(f.sector.workers)
                    .append("\n*|localPay|").append(coins(game.rate(f)))
                    .append("\n*|available|").append(coins(r.cash().available()))
                    .append("\n*|reserved|").append(coins(r.cash().reserved()))
                    .append("\n*|ve:wheat|").append(r.wheat()).append("\n*|ve:bread|").append(r.bread())
                    .append("\n*|PRICE|").append(coins(f.plan().quote()));
            return out.toString();
        }
        StringBuilder extra = new StringBuilder();
        extra.append("\n*|district|").append(f.district).append(" · ").append(district);
        extra.append("\nequity|wallet|").append(coins(m.wallet()))
                .append("\nequity|cashHeld|").append(coins(game.walletHeld(tx, player)))
                .append("\nfinance|stockValue|").append(coins(c.materials())).append(" / ").append(coins(c.finished()))
                .append("\nfinance|loss|").append(coins(c.loss()))
                .append("\nfinance|retired|").append(coins(c.retired()))
                .append("\nfinance|fixed|").append(coins(game.machines().stream().filter(k -> k.company() == f.number)
                        .mapToLong(Machine::cost).sum()))
                .append("\nfinance|operations|").append(coins(c.operatingCash()))
                .append("\nfinance|capital|").append(coins(r.shares().stream().mapToLong(Share::capital).sum()))
                .append("\nfinance|totalPaid|").append(coins(r.shares().stream().mapToLong(Share::dividends).sum()))
                .append("\ncompany|batch|").append(r.batch() == null ? "—" :
                        r.batch().workers() + " · " + coins(r.batch().payroll()) + " → " + r.batch().due());
        extra.append("\npolicy|plan|").append(f.plan().reason())
                .append("\npolicy|").append(f.policy.mode()).append("|×").append(f.policy.lines())
                .append("\npolicy|TARGET|").append(f.policy.target())
                .append("\npolicy|BUFFER|").append(f.policy.reserve())
                .append("\npolicy|FLOOR|").append(coins(f.policy.cash()))
                .append("\npolicy|PRICE|").append(coins(f.plan().quote()))
                .append("\npolicy|LIMIT|").append(coins(f.plan().ceiling()));
        int lines = number <= 2 ? 1 : (int) game.machines().stream().filter(x -> x.company() == number
                && x.site() != null && x.health() > 0).count();
        int planned = Math.min(lines, f.policy.lines()) * f.workers();
        int spare = REGIONS.get(f.district).workers() - game.indicators().get(f.district).employed();
        extra.append("\ncompany|payIndex|").append(coins(game.rates(f.district).base()))
                .append("\ncompany|").append(f.wage).append("|").append(coins(game.rate(f)))
                .append("\ncompany|payPlan|").append(planned).append(" / ").append(spare)
                .append("\ncompany|payCost|").append(coins(game.rate(f) * planned))
                .append("\ncompany|payDelta|").append(coins((game.rate(f)-game.rates(f.district).base())*planned))
                .append("\ncompany|gap|").append(Math.max(0,planned-spare-(r.batch()==null ? 0 : r.batch().workers())));
        long day = com.bbmurloc.victoriaeconomics.prototype.Operations.day(m.tick());
        statistics(extra, "allTime", game.operations(number, -1));
        statistics(extra, "today", game.operations(number, day));
        if (day > 0) statistics(extra, "previous", game.operations(number, day - 1));
        var manager = game.manager(f);
        boolean internal = player.equals(manager) || r.mine().units() > 0;
        if (internal || f.listed) extra.append("\nboard|manager|").append(manager == null ? "—" :
                (player.equals(manager) ? "* " : "") + manager);
        extra.append("\nboard|authority|").append(player.equals(manager) ? "✓" : "—");
        for (var motion : game.proposals(number)) {
            long weight = game.weight(motion.id(), r.mine().owner());
            if (!internal && !f.listed && (weight == 0 || !motion.state(m.tick()).equals("OPEN"))) continue;
            extra.append("\nboard|").append(motion.motion()).append("|#").append(motion.id())
                    .append("\nboard|").append(motion.state(m.tick())).append("|")
                    .append(motion.yes()).append(" / ").append(motion.no()).append(" / ").append(motion.total());
            if (motion.target() != null) extra.append("\nboard|nominee|").append(motion.target());
            switch (motion.motion()) {
                case DIVIDEND -> extra.append("\nboard|DIVIDEND|").append(coins(motion.value()));
                case RAISE -> extra.append("\nboard|offer|").append(NEW_UNITS).append(" × ").append(coins(ISSUE_PRICE));
                default -> {}
            }
            if (motion.state(m.tick()).equals("OPEN"))
                extra.append("\nboard|ballot|").append(weight).append(" / ").append(motion.deadline());
        }
        securities(game, r, extra);
        RegionPanel.append(extra, game, f, m.tick(), internal);
        for (var stats : game.indicators()) {
            var local = stats.local();
            var latest = game.history(local.district(), f.sector.good, 1);
            extra.append("\noverview|zone").append(local.district()).append("|").append(stats.employed())
                    .append(" / ").append(local.purchased()).append(" / ").append(coins(stats.savings()));
            extra.append("\ngoods|zone").append(local.district()).append("|")
                    .append(latest.isEmpty() ? "—" : coins(latest.getFirst().price()))
                    .append(" · ").append(stats.ore()).append("/").append(stats.coal());
        }
        for (var cargo : game.cargo()) if (cargo.buyer() == number)
            extra.append("\ngoods|cargo|").append(cargo.good()).append(" ×").append(cargo.quantity())
                    .append(" → ").append(cargo.due());
        for (var other : game.companies()) {
            extra.append("\ngoods|").append(other.sector).append("|#").append(other.number).append(" R").append(other.district)
                    .append(" ").append(game.available(other, other.sector.good)).append(" @").append(coins(other.plan().quote()));
            extra.append("\noverview|").append(other.sector).append("|#").append(other.number).append(" ").append(other.name);
        }
        for (var sector : Sector.values()) {
            long count = game.available(f, sector.good);
            if (count > 0 || f.sector.needs(sector.good) || f.sector == sector)
                extra.append("\ncompany|").append(sector.good).append("|").append(count);
        }
        for (var sale : game.history(f.district, f.sector.good, 10))
            extra.append("\ngoods|trade|").append(sale.tick()).append(" · ").append(sale.quantity())
                    .append(" @").append(coins(sale.price()));
        for (var kit : game.machines()) if (kit.company() == number) {
            long due = game.arrival(kit.id());
            if (due > m.tick()) extra.append("\ncompany|cargo|#").append(kit.id()).append(" → ").append(due);
            extra.append("\ncompany|machine|#").append(kit.id()).append(" ").append(kit.health()).append("% @").append(coins(kit.cost())).append(" ")
                    .append(kit.site() == null ? "—" : kit.site().key());
        }
        String result = "*|" + f.sector + "|#" + number + " " + f.name
                + "\noverview|tick|" + m.tick() + "\noverview|wallet|" + coins(m.wallet())
                + "\ncompany|plan|" + f.plan().reason()
                + (number <= 2 ? "" : "\ncompany|marker." + f.sector + "|")
                + "\ngoods|quote|" + coins(f.plan().quote()) + " / "
                + (f.sector.input == 0 ? "—" : coins(f.plan().ceiling()))
                + "\nfinance|available|" + coins(r.cash().available())
                + "\nfinance|reserved|" + coins(r.cash().reserved())
                + "\nfinance|distributable|" + coins(r.distributable())
                + "\nfinance|wages|" + coins(c.wages()) + " / " + coins(c.purchases())
                + "\nequity|units|" + r.mine().units() + " / " + r.shares().stream().mapToLong(s -> s.units()).sum()
                + "\nequity|paid|" + coins(r.mine().capital()) + " / " + coins(r.mine().dividends())
                + "\nequity|offer|" + (f.plan().offering() ? NEW_UNITS + " × " + coins(ISSUE_PRICE) : "—")
                + extra;
        if (internal) return result;
        // Public supply is a standing offer. Never transmit private sites, plans, cargo or unlisted accounts.
        return result.lines().filter(line -> !line.startsWith("policy|") && !line.startsWith("company|")
                && !line.startsWith("goods|cargo|") && !line.startsWith("goods|quote|")
                && !line.startsWith("equity|holder|") && (f.listed || !line.startsWith("finance|")))
                .collect(java.util.stream.Collectors.joining("\n"));
    }

    private static void securities(Prototype game, Prototype.Report r, StringBuilder out) {
        var firm = r.firm();
        var me = r.mine().owner();
        var fills = game.fills(firm);
        var orders = game.book(firm);
        long reserved = 0;
        for (Order o : orders) if (!o.bid() && o.owner().equals(me)) reserved += o.remaining();
        out.append("\nequity|listed|").append(firm.listed ? "✓" : "—")
                .append("\nequity|votes|").append(firm.round)
                .append("\nequity|sellheld|").append(reserved)
                .append("\nequity|last|").append(fills.isEmpty() ? "—" : coins(fills.getFirst().price()));
        if(fills.isEmpty()) out.append("\nequity|fewPrices|—");
        else {
            out.append("\nequity|chart|");
            for (Fill fill : fills.reversed()) out.append(fill.price()).append(",");
        }
        for (Order order : orders) {
            out.append("\nequity|").append(order.bid() ? "BID" : "ASK").append("|")
                    .append(order.owner().equals(me) ? "*" : "").append(order.id()).append(" ")
                    .append(order.remaining()).append("@").append(coins(order.price()));
        }
        for (var fill : fills)
            out.append("\nequity|trade|").append(fill.tick()).append(" · ").append(fill.units()).append("@")
                    .append(coins(fill.price()));
        for (var h : r.shares()) if (h.units() > 0)
            out.append("\nequity|holder|").append(h.owner().equals(me) ? "*" : "")
                    .append(h.owner().toString(), 0, 8).append(" ×").append(h.units());
        for (var company : game.companies()) {
            for (var h : game.register(company)) if (h.owner().equals(me)) {
                var sales = game.fills(company);
                String gain = h.units() == 0 ? "0.00" : sales.isEmpty() ? "—"
                        : coins(Math.multiplyExact(h.units(), sales.getFirst().price()) - h.basis());
                out.append("\nequity|position|#").append(company.number).append(" ×").append(h.units())
                        .append(" / ").append(coins(h.basis()))
                        .append("\nequity|gains|").append(coins(h.realized())).append(" / ").append(gain)
                        .append("\nequity|income|").append(coins(h.dividends()));
            }
        }
    }


    private static void statistics(StringBuilder out, String key, com.bbmurloc.victoriaeconomics.prototype.Operations x) {
        out.append("\nfinance|").append(key).append("|────────")
                .append("\nfinance|made|").append(x.made())
                .append("\nfinance|sold|").append(x.sold())
                .append("\nfinance|stockChange|").append(x.change())
                .append("\nfinance|utilization|").append(x.utilization())
                .append("\nfinance|unitCost|").append(x.unitCost())
                .append("\nfinance|margin|").append(x.unitMargin())
                .append("\nfinance|revenue|").append(coins(x.revenue()))
                .append("\nfinance|earnings|").append(coins(x.profit()))
                .append("\nfinance|operations|").append(coins(x.cashFlow()));
    }

}

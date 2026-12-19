package com.bbmurloc.victoriaeconomics.server;

import com.bbmurloc.victoriaeconomics.accounting.Money;
import com.bbmurloc.victoriaeconomics.prototype.Prototype;
import com.bbmurloc.victoriaeconomics.prototype.Exchange;
import com.bbmurloc.victoriaeconomics.prototype.PrototypeRepository.*;
import com.bbmurloc.victoriaeconomics.prototype.Scenario.Sector;
import com.bbmurloc.victoriaeconomics.time.EconomicScheduler.Execution;
import com.lowdragmc.lowdraglib2.gui.factory.PlayerUIMenuType;
import com.lowdragmc.lowdraglib2.gui.sync.SyncValue;
import com.lowdragmc.lowdraglib2.gui.sync.rpc.RPCEvent;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.*;
import com.lowdragmc.lowdraglib2.gui.ui.elements.*;
import com.lowdragmc.lowdraglib2.syncdata.SyncValueHolder;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.common.util.FakePlayer;

import static com.bbmurloc.victoriaeconomics.prototype.Prototype.coins;

/** One menu per connection. The only synchronized value travels server -> client. */
public final class EconomyWindow {
    private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("victoria_economics", "economy");
    private static final String[] PAGES = {"overview", "company", "goods", "finance", "equity"};
    private static final String[] ACTIONS = {"FARM BAKERY MINE PIT MILL WORKS", "START STOP KIT INSTALL REMOVE", "PRICE LIMIT BUY ORDER", "DIVIDEND", "RAISE APPROVE INVEST LIST BID ASK CANCEL GIVE"};
    private final TextField firm = new TextField().setText("1");
    private final TextField price = new TextField().setText("0.40");
    private final TextField quantity = new TextField().setText("20");
    private final TextField reference = new TextField().setText("River");
    private final Label status = new Label().setValue(tr("ready"));
    private final ScrollerView rows = new ScrollerView();
    private final UIElement actions = new UIElement();
    private final SyncValue<String> snapshot = new SyncValue<>("economy", String.class, "");
    private int page;
    private String pending;
    private String data = "";
    private boolean busy;
    private final ModularUI ui;
    private final com.lowdragmc.lowdraglib2.gui.sync.rpc.RPCEmitter rpc;

    public static void register() {
        PlayerUIMenuType.register(ID, player -> p -> new EconomyWindow(p).ui);
    }

    static boolean open(ServerPlayer player) { return PlayerUIMenuType.openUI(player, ID); }

    private static Component tr(String key) { return Component.translatable("vep." + key); }

    private static UIElement row(int height) {
        return new UIElement().layout(s -> s.flexDirection(FlexDirection.ROW).height(height).flexShrink(0));
    }

    private static Button button(String key, int width, Runnable click) {
        var b = new Button().setText(tr(key));
        b.layout(s -> s.width(width).height(18));
        b.setOnClick(e -> click.run());
        return b;
    }

    private EconomyWindow(Player player) {
        boolean client = player.level().isClientSide();
        var body = row(206).layout(s -> s.width(308).paddingAll(5))
                .style(s -> s.background(new ColorRectTexture(0xfa102331)));
        var nav = new UIElement().layout(s -> s.width(71));
        nav.addChild(new Label().setValue(Component.literal("§6VE  /  §f◆")));
        for (int i = 0; i < PAGES.length; i++) {
            int tab = i;
            nav.addChild(button(PAGES[i], 68, () -> {
                if (client) { page = tab; pending = null; render(); }
            }));
        }
        nav.addChild(new Label().setValue(tr("select")));
        firm.layout(s -> s.width(66).height(16));
        nav.addChild(firm);
        nav.addChild(button("refresh", 68, () -> { if (client) submit("refresh"); }));
        nav.addChild(button("confirm", 68, () -> { if (client && pending != null) submit(pending); }));
        var right = new UIElement().layout(s -> s.width(227).paddingAll(3))
                .style(s -> s.background(new ColorRectTexture(0xff193442)));
        rows.layout(s -> s.height(108).flexShrink(0));
        var fields = row(19);
        price.layout(s -> s.width(54).height(17));
        quantity.layout(s -> s.width(34).height(17));
        reference.layout(s -> s.width(67).height(17));
        fields.addChildren(new Label().setValue(tr("amount")), price,
                new Label().setValue(Component.literal(" × ")), quantity,
                new Label().setValue(Component.literal(" # ")), reference);
        actions.layout(s -> s.height(39).flexShrink(0));
        right.addChildren(rows, fields, actions, status);
        snapshot.setAcceptSync(client);
        snapshot.setToSync(!client);
        body.addSyncValue(snapshot);
        body.addChildren(nav, right);
        ui = ModularUI.of(UI.of(body), player);
        rpc = body.addRPCEvent(new RPCEvent(new SyncValueHolder<?>[]{new SyncValueHolder<>("form", String.class, "")},
                new SyncValueHolder<>("accepted", Boolean.class, false), values ->
                player instanceof ServerPlayer sp && values[0] instanceof String form && request(sp, form)));
        if (client) {
            snapshot.addListener(value -> {
                data = value;
                var lines = data.split("\n");
                if (lines.length > 1 && lines[1].startsWith("*|")) firm.setText(lines[1].split("#")[1].split(" ")[0]);
                busy = false;
                render();
            });
            render();
        }
    }

    private String form(String action) {
        return action + "|" + firm.getValue() + "|" + price.getValue() + "|" + quantity.getValue() + "|" + reference.getValue();
    }

    private void submit(String action) {
        if (busy) return;
        String input = form(action);
        if (!action.equals("refresh") && !input.equals(confirmed)) {
            status.setValue(tr("check"));
            pending = null;
            return;
        }
        pending = null;
        busy = true;
        status.setValue(tr("wait"));
        if (!rpc.<Boolean>send(ok -> { if (!ok) denied(); }, input + "|" + UUID.randomUUID())) denied();
    }

    private void denied() { busy = false; status.setValue(tr("denied")); }

    private String confirmed;

    private void render() {
        rows.clearAllScrollViewChildren();
        actions.clearAllChildren();
        String[] lines = data.split("\n");
        if (!data.isEmpty()) {
            String[] result = lines[0].split("\\|", 3);
            status.setValue(Component.empty().append(tr(result[1])).append(" ").append(message(result[2])));
        }
        var heading = row(15);
        heading.addChild(new Label().setValue(Component.empty().append("§6").append(tr(PAGES[page]))));
        rows.addScrollViewChild(heading);
        rows.addScrollViewChild(new Label().setValue(tr("guide." + PAGES[page])));
        for (int i = 1; i < lines.length; i++) {
            String[] cells = lines[i].split("\\|", 3);
            if (!cells[0].equals("*") && !cells[0].equals(PAGES[page])) continue;
            if (cells.length != 3) continue;
            if (cells[1].equals("chart")) {
                chart(cells[2]);
                continue;
            }
            var line = row(14);
            var label = new Label().setValue(Component.empty().append("§b").append(tr(cells[1])));
            label.layout(s -> s.width(85));
            line.addChildren(label, new Label().setValue(cells[1].equals("plan")
                    ? message(cells[2]) : Component.literal(cells[2])));
            rows.addScrollViewChild(line);
        }
        rows.addScrollViewChild(new Label().setValue(tr("hint." + PAGES[page])));
        int index = 0;
        UIElement bar = null;
        for (String name : ACTIONS[page].split(" ")) {
            if (name.isEmpty()) continue;
            if (index++ % 4 == 0) actions.addChild(bar = row(19));
            bar.addChild(button(name, 54, () -> {
                if (busy) return;
                pending = name;
                confirmed = form(name);
                status.setValue(Component.empty().append(tr("check")).append(" #" + firm.getValue() + " ")
                        .append(tr(name)).append(" " + terms(name)));
            }));
        }
    }

    private boolean current(ServerPlayer sp) {
        var server = sp.getServer();
        return server != null && server.isSameThread() && !ui.isRemoved() && sp.containerMenu == ui.getMenu()
                && !(sp instanceof FakePlayer) && server.getPlayerList().getPlayer(sp.getUUID()) == sp
                && PrototypeCommands.allowsSession(server);
    }

    private boolean request(ServerPlayer sp, String form) {
        if (busy || form.length() > 160 || !current(sp)) return false;
        var ready = ServerDatabaseLifecycle.economy();
        if (ready == null || !ready.isDone() || ready.isCompletedExceptionally()) return false;
        var app = ready.getNow(null);
        if (app.prototype() == null) return false;
        UUID player = sp.getUUID();
        var server = sp.getServer();
        var parts = form.split("\\|", -1);
        if (parts.length != 6 || form.chars().anyMatch(Character::isISOControl)) return false;
        busy = true;
        var target = parts[0].equals("GIVE") ? server.getPlayerList().getPlayerByName(parts[4]) : null;
        UUID recipient = target == null || target instanceof FakePlayer ? null : target.getUUID();
        int district = com.bbmurloc.victoriaeconomics.prototype.Scenario.district(sp.getBlockX(), sp.getBlockZ());
        var site = form.startsWith("INSTALL|") ? ProductionSites.latest(sp) : null;
        app.runtime().submit(tx -> apply(app.prototype(), tx, player, form, site, district, recipient)).whenComplete((result, error) ->
                server.execute(() -> {
                    busy = false;
                    if (!current(sp)) return;
                    String response;
                    if (error == null) response = "ok|\n" + result.result();
                    else {
                        var cause = error instanceof java.util.concurrent.CompletionException ? error.getCause() : error;
                        if (cause instanceof IllegalArgumentException || cause instanceof ArithmeticException)
                            response = "denied|" + cause.getMessage();
                        else {
                            com.mojang.logging.LogUtils.getLogger().error("Economy menu", cause);
                            response = "failed|";
                        }
                    }
                    snapshot.setValue(UUID.randomUUID() + "|" + response);
                }));
        return true;
    }

    private static String apply(Prototype game, Execution tx, UUID player, String form, com.bbmurloc.victoriaeconomics.prototype.PrototypeRepository.Site site, int district, UUID recipient) {
        String[] a = form.split("\\|", -1);
        if (a.length != 6 || !a[1].matches("[0-9]{1,2}")) throw new IllegalArgumentException("Firm #");
        int number = Integer.parseInt(a[1]);
        UUID request = UUID.fromString(a[5]);
        switch (a[0]) {
            case "refresh" -> {}
            case "LIST", "APPROVE", "BID", "ASK", "CANCEL", "GIVE" -> {
                var command = Exchange.Command.valueOf(a[0]);
                long units = switch (command) {
                    case LIST, APPROVE -> 0;
                    default -> Long.parseLong(a[3]);
                };
                long price = command == Exchange.Command.BID || command == Exchange.Command.ASK
                        ? Money.parse(a[2]).minor() : 0;
                game.exchange(tx, player, number, command, units, price, recipient, request);
            }
            case "ORDER" -> game.order(tx, player, number, Integer.parseInt(a[4]), Integer.parseInt(a[3]), Money.parse(a[2]).minor(), request);
            case "FARM", "BAKERY", "MINE", "PIT", "MILL", "WORKS" -> number = game.found(tx, player, a[4], Sector.valueOf(a[0]),
                    Integer.parseInt(a[3]), district, request);
            case "KIT", "INSTALL", "REMOVE" -> game.equipment(tx, player, number,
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
        var m = game.market(tx, player);
        var r = game.report(tx, player, number);
        var f = r.firm();
        var c = f.costs();
        StringBuilder extra = new StringBuilder();
        extra.append("\n*|district|").append(f.district).append(" · ").append(district);
        extra.append("\nequity|wallet|").append(coins(m.wallet()))
                .append("\nequity|cashHeld|").append(coins(game.walletHeld(tx, player)))
                .append("\nfinance|stockValue|").append(coins(c.materials())).append(" / ").append(coins(c.finished()))
                .append("\nfinance|fixed|").append(coins(game.machines().stream().filter(k -> k.company() == f.number)
                        .mapToLong(Machine::cost).sum()))
                .append("\nfinance|operations|").append(coins(c.operatingCash()))
                .append("\nfinance|capital|").append(coins(r.shares().stream().mapToLong(Share::capital).sum()))
                .append("\nfinance|totalPaid|").append(coins(r.shares().stream().mapToLong(Share::dividends).sum()))
                .append("\ncompany|batch|").append(r.batch() == null ? "—" :
                        r.batch().workers() + " · " + coins(r.batch().payroll()) + " → " + r.batch().due());
        securities(game, r, extra);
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
            extra.append("\ncompany|machine|#").append(kit.id()).append(" ").append(kit.health()).append("% ")
                    .append(kit.site() == null ? "—" : kit.site().key());
        }
        return "*|" + f.sector + "|#" + number + " " + f.name + extra
                + "\noverview|tick|" + m.tick() + "\noverview|wallet|" + coins(m.wallet())
                + "\noverview|residents|" + coins(m.residents()) + "\noverview|jobs|" + m.employed()
                + "\noverview|consumed|" + m.region().purchased()
                + "\ncompany|plan|" + f.plan().reason() + "\ncompany|stock|" + r.wheat() + " / " + r.bread()
                + "\ngoods|stock|" + r.wheat() + " / " + r.bread()
                + "\ngoods|quote|" + coins(f.plan().quote()) + " / " + coins(f.plan().ceiling())
                + "\nfinance|cash|" + coins(r.cash().available()) + " / " + coins(r.cash().reserved())
                + "\nfinance|sales|" + coins(c.revenue()) + " / " + coins(c.cogs())
                + "\nfinance|profit|" + coins(c.profit()) + " / " + coins(r.distributable())
                + "\nfinance|wages|" + coins(c.wages()) + " / " + coins(c.purchases())
                + "\nequity|units|" + r.mine().units() + " / " + r.shares().stream().mapToLong(s -> s.units()).sum()
                + "\nequity|paid|" + coins(r.mine().capital()) + " / " + coins(r.mine().dividends())
                + "\nequity|offer|" + (f.plan().offering() ? "10 × 10.00" : "—");
    }

    private void chart(String prices) {
        var values = java.util.Arrays.stream(prices.split(",")).mapToLong(Long::parseLong).toArray();
        long peak = java.util.Arrays.stream(values).max().orElseThrow();
        var graph = row(38);
        for (long value : values) {
            int h = (int) Math.max(1, 34 * value / peak);
            var column = new UIElement().layout(s -> s.width(12).height(36));
            column.addChild(new UIElement().layout(s -> s.height(34 - h)));
            column.addChild(new UIElement().layout(s -> s.width(10).height(h))
                    .style(s -> s.background(new ColorRectTexture(0xff5cd5b7))));
            graph.addChild(column);
        }
        rows.addScrollViewChild(graph);
    }

    private static void securities(Prototype game, Prototype.Report r, StringBuilder out) {
        var firm = r.firm();
        var me = r.mine().owner();
        var fills = game.fills(firm);
        var orders = game.book(firm);
        long reserved = 0;
        for (Order o : orders) if (!o.bid() && o.owner().equals(me)) reserved += o.remaining();
        out.append("\nequity|listed|").append(firm.listed ? "✓" : "—")
                .append("\nequity|votes|").append(firm.round).append(" / ").append(game.approvals(firm))
                .append("\nequity|sellheld|").append(reserved)
                .append("\nequity|last|").append(fills.isEmpty() ? "—" : coins(fills.getFirst().price()));
        if (!fills.isEmpty()) {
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

    private String terms(String action) {
        return switch (action) {
            case "KIT" -> Prototype.coins(com.bbmurloc.victoriaeconomics.prototype.Scenario.KIT_COST);
            case "RAISE", "INVEST" -> "10 × 10.00";
            case "FARM", "BAKERY", "MINE", "PIT", "MILL", "WORKS" -> reference.getValue() + " ×" + quantity.getValue() + " @10";
            case "ORDER" -> "#" + reference.getValue() + " ×" + quantity.getValue() + " @" + price.getValue();
            case "GIVE" -> reference.getValue() + " ×" + quantity.getValue();
            case "BID", "ASK" -> quantity.getValue() + " @" + price.getValue();
            case "CANCEL", "INSTALL", "REMOVE" -> "#" + quantity.getValue();
            case "DIVIDEND", "PRICE", "BUY", "LIMIT" -> price.getValue();
            default -> "";
        };
    }

    private static Component message(String text) {
        return switch (text) {
            case "已停产" -> tr("message.0");
            case "生产中" -> tr("message.1");
            case "已完工" -> tr("message.2");
            case "下个周期尝试开工" -> tr("message.3");
            case "本批完成后停产" -> tr("message.4");
            case "工资资金不足" -> tr("message.5");
            case "麦价高于采购上限" -> tr("message.6");
            case "劳动力不足" -> tr("message.7");
            case "成品仓满" -> tr("message.8");
            case "采购资金不足" -> tr("message.9");
            case "原料仓容量不足" -> tr("message.10");
            case "农场小麦不足" -> tr("message.11");
            case "交易权限受限" -> tr("message.12");
            case "主体或资产受限" -> tr("message.13");
            case "主体或资产受限，待核验" -> tr("message.14");
            case "仅面包厂可指定本次小麦最高单价" -> tr("message.15");
            case "本轮已发起或已完成" -> tr("message.16");
            case "没有可认购的定向发行" -> tr("message.17");
            case "分红超过可分配收益或可用现金" -> tr("message.18");
            case "单价范围 0.01～1000.00" -> tr("message.19");
            case "请服主先执行 /vep init" -> tr("message.20");
            case "No capacity" -> tr("message.21");
            case "Off" -> tr("message.22");
            case "Check site" -> tr("message.23");
            case "Deposit exhausted" -> tr("message.24");
            case "Above limit" -> tr("message.25");
            case "Await shipment" -> tr("message.26");
            case "Use import" -> tr("message.27");
            case "No input recipe" -> tr("message.28");
            case "Name, region or units" -> tr("message.29");
            case "Name or capacity" -> tr("message.30");
            case "Select your own firm" -> tr("message.31");
            case "No kits or slots left" -> tr("message.32");
            case "Not your kit" -> tr("message.33");
            case "Check marker and space" -> tr("message.34");
            case "Remove first" -> tr("message.35");
            case "Not installed" -> tr("message.36");
            case "Order terms" -> tr("message.37");
            case "Import inputs or bread" -> tr("message.38");
            case "One machine per order" -> tr("message.39");
            case "No machine slot" -> tr("message.40");
            case "Wrong material" -> tr("message.41");
            case "Choose online player" -> tr("message.42");
            case "Check landed price or capacity" -> tr("message.43");
            case "Majority approval required" -> tr("message.44");
            case "Already public" -> tr("message.45");
            case "No vote" -> tr("message.46");
            case "Check free shares" -> tr("message.47");
            case "Not your open order" -> tr("message.48");
            case "Check listing, quantity and price" -> tr("message.49");
            case "Not enough free shares" -> tr("message.50");
            case "Self trade" -> tr("message.51");
            case "Book full" -> tr("message.52");
            case "Insufficient shares" -> tr("message.53");
            case "Insufficient stock" -> tr("message.54");
            case "Unknown firm" -> tr("message.55");
            case "All initial grants claimed" -> tr("message.56");
            case "Executor has no authority for this actor and operation" -> tr("message.57");
            case "Insufficient available funds or self-transfer" -> tr("message.58");
            case "Insufficient funds or duplicate trade hold" -> tr("message.59");
            case "Amount must be positive" -> tr("message.60");
            case "Expected an amount with at most two decimal places" -> tr("message.61");
            case "Missing ve:wheat" -> tr("message.62");
            case "Missing ve:coal" -> tr("message.63");
            case "Missing ve:raw_iron" -> tr("message.64");
            case "Missing ve:iron_ingot" -> tr("message.65");
            default -> Component.literal(text);
        };
    }
}

package com.bbmurloc.victoriaeconomics.server;

import com.bbmurloc.victoriaeconomics.accounting.Money;
import com.bbmurloc.victoriaeconomics.prototype.Prototype;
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
    private static final String[] ACTIONS = {"FARM BAKERY MINE PIT MILL WORKS", "START STOP KIT INSTALL REMOVE", "PRICE LIMIT BUY ORDER", "DIVIDEND", "RAISE INVEST"};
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
            snapshot.addListener(value -> { data = value;
                var lines = data.split("\n");
                if (lines.length > 1 && lines[1].startsWith("*|")) firm.setText(lines[1].split("#")[1].split(" ")[0]);
                busy = false; render(); });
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
            status.setValue(Component.empty().append(tr(result[1])).append(" " + result[2]));
        }
        var heading = row(15);
        heading.addChild(new Label().setValue(Component.empty().append("§6").append(tr(PAGES[page]))));
        rows.addScrollViewChild(heading);
        for (int i = 1; i < lines.length; i++) {
            String[] cells = lines[i].split("\\|", 3);
            if (!cells[0].equals("*") && !cells[0].equals(PAGES[page])) continue;
            if (cells.length != 3) continue;
            var line = row(14);
            var label = new Label().setValue(Component.empty().append("§b").append(tr(cells[1])));
            label.layout(s -> s.width(85));
            line.addChildren(label, new Label().setValue(Component.literal(cells[2])));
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
                        .append(tr(name)).append(" " + price.getValue() + " ×" + quantity.getValue() + " #" + reference.getValue()));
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
        busy = true;
        int district = com.bbmurloc.victoriaeconomics.prototype.Scenario.district(sp.getBlockX(), sp.getBlockZ());
        var site = form.startsWith("INSTALL|") ? ProductionSites.latest(sp) : null;
        app.runtime().submit(tx -> apply(app.prototype(), tx, player, form, site, district)).whenComplete((result, error) ->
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

    private static String apply(Prototype game, Execution tx, UUID player, String form, com.bbmurloc.victoriaeconomics.prototype.PrototypeRepository.Site site, int district) {
        String[] a = form.split("\\|", -1);
        if (a.length != 6 || !a[1].matches("[0-9]{1,2}")) throw new IllegalArgumentException("Firm #");
        int number = Integer.parseInt(a[1]);
        UUID request = UUID.fromString(a[5]);
        switch (a[0]) {
            case "refresh" -> {}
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
}

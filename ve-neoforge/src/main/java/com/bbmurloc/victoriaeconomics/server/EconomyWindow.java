package com.bbmurloc.victoriaeconomics.server;

import com.bbmurloc.victoriaeconomics.prototype.Prototype;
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
import static com.bbmurloc.victoriaeconomics.prototype.Scenario.*;

/** One menu per connection. The only synchronized value travels server -> client. */
public final class EconomyWindow {
    private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("victoria_economics", "economy");
    private static final String[] PAGES = {"overview", "company", "goods", "finance", "equity", "policy", "board", "regions", "talks", "research"};
    private static final String[] ACTIONS = {"FARM BAKERY MINE PIT MILL WORKS", "START STOP KIT INSTALL REMOVE RETIRE PAY", "PRICE LIMIT BUY ORDER", "DIVIDEND", "RAISE INVEST LIST BID ASK CANCEL GIVE", "FULL CAPPED TARGET BUFFER FLOOR PRICE LIMIT", "APPOINT DISMISS APPROVE REJECT RAISE DIVIDEND LIST", "LOCAL IMPORT ORDER MOVE"};
    final TextField firm = new TextField().setText("1");
    final TextField price = new TextField().setText("0.40");
    final TextField quantity = new TextField().setText("20");
    final TextField reference = new TextField().setText("River");
    private final ScrollerView status = new ScrollerView();
    int column;
    int viewport;
    private int ticks;
    private MultiplayerPanel panel;
    private TradeDesk desk;
    private boolean polling;
    private boolean writing;
    private String refreshAction() { return page==10 ? "X:read" : page >= 8 ? panel.read(page) : "refresh"; }

    void preview(String action, String description) {
        if (busy) return;
        pending = action;
        confirmed = form(action);
        notice(Component.empty().append(tr("check")).append(" " + description));
    }

    void redraw() {
        pending = null;
        render();
    }

    void refresh() { submit(refreshAction()); }
    public interface Metrics {
        int width();
        int height();
        int pixels(String text);
        UIElement plot(Plot plot,int width,int height,java.util.function.IntConsumer click);
        UIElement board(com.bbmurloc.victoriaeconomics.prototype.HexBoard board, UUID me,
                        java.util.Set<com.bbmurloc.victoriaeconomics.prototype.HexBoard.Cell> highlights,
                        com.bbmurloc.victoriaeconomics.prototype.HexBoard.Cell selected, int width, int height,
                        java.util.function.Consumer<com.bbmurloc.victoriaeconomics.prototype.HexBoard.Cell> click);
    }
    public static Metrics metrics;
    Metrics font;
    final ScrollerView rows = new ScrollerView();
    final UIElement actions = new UIElement();
    private final SyncValue<String> snapshot = new SyncValue<>("economy", String.class, "");
    private boolean payroll;
    private int page;
    private String pending;
    private String data = "";
    private String selection;
    private boolean busy;
    private final ModularUI ui;
    private final com.lowdragmc.lowdraglib2.gui.sync.rpc.RPCEmitter rpc;

    public static void register() {
        PlayerUIMenuType.register(ID, player -> p -> new EconomyWindow(p).ui);
    }

    static boolean open(ServerPlayer player) { return PlayerUIMenuType.openUI(player, ID); }

    static Component tr(String key) { return Component.translatable("vep." + key); }

    static UIElement row(int height) {
        return new UIElement().layout(s -> s.flexDirection(FlexDirection.ROW).height(height).flexShrink(0));
    }

    static Button button(String key, int width, Runnable click) {
        var b = new Button().setText(tr(key));
        b.layout(s -> s.width(width).height(18));
        b.setOnClick(e -> click.run());
        return b;
    }

    private EconomyWindow(Player player) {
        boolean client = player.level().isClientSide();
        font = client ? metrics : null;
        int width = font == null ? 312 : Math.clamp(font.width() - 8, 312, 640);
        int height = font == null ? 232 : Math.clamp(font.height() - 8, 232, 420);
        column = width - 100;
        viewport = height - 110;
        if (client) { panel = new MultiplayerPanel(this); desk = new TradeDesk(this,player.getUUID()); }
        var body = row(height).layout(s -> s.width(width).paddingAll(5))
                .style(s -> s.background(new ColorRectTexture(0xfa102331)));
        var nav = new UIElement().layout(s -> s.width(71));
        if (client) nav.addEventListener(com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents.TICK, event -> {
            if (page >= 8 && !busy && pending == null && ++ticks >= 40) {
                ticks = 0;
                polling = true;
                refresh();
            }
        });
        nav.addChild(button("commerce",68,() -> { if(client) commerce(); }).layout(s -> s.height(14)));
        for (int i = 0; i < PAGES.length; i++) {
            int tab = i;
            nav.addChild(button(PAGES[i], 68, () -> {
                if (client && !busy) {
                    boolean changed = page >= 8 || tab >= 8;
                    payroll = false;
                    page = tab;
                    pending = null;
                    if (changed) {
                        data = "";
                        panel.reset();
                    }
                    render();
                    if (changed) refresh();
                }
            }).layout(s -> s.height(15).flexShrink(0)));
        }
        nav.addChild(new Label().setValue(tr("select")));
        firm.layout(s -> s.width(66).height(16));
        nav.addChild(firm);
        nav.addChild(button("refresh", 68, () -> { if (client) refresh(); }));
        nav.addChild(button("confirm", 68, () -> { if (client && pending != null) submit(pending); }));
        var right = new UIElement().layout(s -> s.width(width - 81).paddingAll(3))
                .style(s -> s.background(new ColorRectTexture(0xff193442)));
        rows.layout(s -> s.height(height - 110).flexShrink(0));
        var fields = row(19);
        price.layout(s -> s.width(54).height(17));
        quantity.layout(s -> s.width(38).height(17));
        reference.layout(s -> s.width(column - 144).height(17));
        fields.addChildren(new Label().setValue(tr("amount")), price,
                new Label().setValue(Component.literal(" × ")), quantity,
                new Label().setValue(Component.literal(" # ")), reference);
        actions.layout(s -> s.height(39).flexShrink(0));
        status.layout(s -> s.height(34).flexShrink(0));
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
            notice(tr("ready"));
            snapshot.addListener(value -> {
                if (value.isEmpty()) return;
                polling = false;
                if (page==10 && value.contains("\n$")) desk.receive(value.substring(value.indexOf("\n$")+2));
                if (page >= 8 && value.contains("\n@")) {
                    panel.receive(value.substring(value.indexOf("\n@") + 2));
                    if (writing) panel.done();
                }
                data = value;
                var lines = data.split("\n");
                if (lines.length > 1 && lines[1].startsWith("*|")) {
                    selection = lines[1].split("#")[1].split(" ")[0];
                    firm.setText(selection);
                }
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
        if (!action.equals(refreshAction()) && !input.equals(confirmed)) {
            notice(tr("check"));
            pending = null;
            return;
        }
        pending = null;
        writing = !action.equals(refreshAction());
        busy = true;
        if (!polling) notice(tr("wait"));
        if (!rpc.<Boolean>send(ok -> { if (!ok) denied(); }, input + "|" + UUID.randomUUID())) denied();
    }

    private void denied() { polling = false; busy = false; notice(tr("denied")); }

    private String confirmed;

    private void render() {
        rows.clearAllScrollViewChildren();
        actions.clearAllChildren();
        String[] lines = data.split("\n");
        if (!data.isEmpty()) {
            String[] result = lines[0].split("\\|", 3);
            if (result.length == 3)
                notice(Component.empty().append(tr(result[1])).append(" ").append(message(result[2])));
        }
        if (page >= 8) {
            if(page==10) desk.draw(); else panel.draw(page);
            return;
        }
        var heading = row(15);
        heading.addChild(new Label().setValue(Component.empty().append("§6").append(tr(PAGES[page]))));
        rows.addScrollViewChild(heading);
        if (data.contains("\n*|resident|")) {
            for (int i = 1; i < lines.length; i++) {
                String[] cells = lines[i].split("\\|",3);
                if (cells.length == 3) field(tr(cells[1]).getString(),
                        cells[1].equals("plan") ? message(cells[2]).getString() : cells[2]);
            }
            return;
        }
        wrap(rows, tr("guide." + PAGES[page]).getString(), "", column);
        for (int i = 1; i < lines.length; i++) {
            String[] cells = lines[i].split("\\|", 3);
            if (!cells[0].equals("*") && !cells[0].equals(PAGES[page])) continue;
            if (cells.length != 3) continue;
            if (cells[1].startsWith("marker.")) {
                wrap(rows, tr(cells[1]).getString(), "", column);
                continue;
            }
            if (cells[1].equals("chart")) {
                chart(cells[2]);
                continue;
            }
            if(cells[1].equals("units") && cells[0].equals("equity")) {
                var parts=cells[2].split(" / ");
                long mine=Long.parseLong(parts[0]),others=Long.parseLong(parts[1])-mine;
                rows.addScrollViewChild(font.plot(new Plot(Plot.Kind.SHARE,java.util.List.of(mine,others),
                        java.util.List.of(tr("self").getString()+" "+mine,tr("others").getString()+" "+others),
                        java.util.List.of()),column,48,index->{}));
            }
            String title = tr(cells[1]).getString();
            String value = cells[1].equals("plan") ? message(cells[2]).getString() : cells[2];
            field(title, value);
        }
        wrap(rows, tr("hint." + PAGES[page]).getString(), "§e", column);

        int index = 0;
        UIElement bar = null;
        for (String name : (payroll ? "MINIMUM LOW STANDARD HIGH TOP BACK" : ACTIONS[page]).split(" ")) {
            if (name.isEmpty()) continue;
            if (index++ % 4 == 0) actions.addChild(bar = row(19));
            bar.addChild(button(name, (column + 4) / 4, () -> {
                if (busy) return;
                if (name.equals("PAY") || name.equals("BACK")) {
                    payroll = name.equals("PAY");
                    pending = null;
                    render();
                    return;
                }
                if (!firm.getValue().equals(selection)) {
                    notice(tr("ready"));
                    return;
                }
                pending = name;
                confirmed = form(name);
                notice(Component.empty().append(tr("check")).append(" #" + firm.getValue() + " ")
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
        var target = (parts[0].equals("GIVE") || parts[0].equals("APPOINT")) ? server.getPlayerList().getPlayerByName(parts[4]) : null;
        UUID recipient = target == null || target instanceof FakePlayer ? null : target.getUUID();
        int district = district(sp.getBlockX(), sp.getBlockZ());
        var site = form.startsWith("INSTALL|") ? ProductionSites.latest(sp) : null;
        java.util.concurrent.CompletableFuture<String> task;
        try {
            if(parts[0].startsWith("X:")) task=Commerce.request(app,sp,parts,()->current(sp));
            else task=app.runtime().submit(tx -> EconomyForm.apply(app.prototype(), tx, player, form, site, district, recipient))
                    .thenApply(r->r.result());
        } catch(IllegalArgumentException invalid) {
            task=java.util.concurrent.CompletableFuture.failedFuture(invalid);
        }
        task.whenComplete((result, error) ->
                server.execute(() -> {
                    busy = false;
                    if (!current(sp)) return;
                    String response;
                    if (error == null) response = EconomyForm.success(result);
                    else {
                        var cause = error instanceof java.util.concurrent.CompletionException ? error.getCause() : error;
                        if (cause instanceof NumberFormatException) response = "denied|Invalid number";
                        else if (cause instanceof IllegalArgumentException || cause instanceof ArithmeticException)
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

    private void chart(String prices) {
        var values=java.util.Arrays.stream(prices.split(",")).limit(32).map(Long::valueOf).toList();
        if(values.size()<2) { field(tr("prices").getString(),tr("fewPrices").getString()); return; }
        field(tr("prices").getString(),coins(values.getLast()));
        rows.addScrollViewChild(font.plot(new Plot(Plot.Kind.PRICE,values,values.stream().map(Prototype::coins).toList(),
                java.util.List.of()),column,54,i->notice(Component.literal(coins(values.get(i))))));
    }

    private String terms(String action) {
        return switch (action) {
            case "KIT" -> Prototype.coins(KIT_COST);
            case "RAISE", "INVEST" -> NEW_UNITS + " × " + coins(ISSUE_PRICE);
            case "FARM", "BAKERY", "MINE", "PIT", "MILL", "WORKS" -> reference.getValue() + " ×" + quantity.getValue() + " @" + coins(ISSUE_PRICE);
            case "ORDER" -> "#" + reference.getValue() + " ×" + quantity.getValue() + " @" + price.getValue();
            case "MOVE" -> "#" + quantity.getValue() + " → #" + reference.getValue() + " " + tr("atCost").getString();
            case "APPOINT" -> reference.getValue();
            case "APPROVE", "REJECT" -> "#" + quantity.getValue();
            case "GIVE" -> reference.getValue() + " ×" + quantity.getValue();
            case "BID", "ASK" -> quantity.getValue() + " @" + price.getValue();
            case "CANCEL", "INSTALL", "REMOVE", "RETIRE" -> "#" + quantity.getValue();
            case "CAPPED", "TARGET", "BUFFER" -> quantity.getValue();
            case "FLOOR", "DIVIDEND", "PRICE", "BUY", "LIMIT" -> price.getValue();
            default -> "";
        };
    }

    private static Component message(String text) {
        return switch (text) {
            case "roadMissing","landConflict","stalePlan","routeFull","coverage","buyerCash","sellerStock","buyerRoom","overBudget","physicalOnly","oreHand","oreLocked","campOnly" -> tr(text);
            case "badEdge", "disconnect", "bakeryOnly", "lockedMethod", "staleSale", "staleMap", "tradeAuthority",
                    "staleQuote", "unmet", "bidFloor", "bidCash" -> tr(text);
            case "Relocation terms" -> tr("moveRules");
            case "Residents only" -> tr("resident");
            case "No proceeds" -> tr("noProceeds");
            case "No manager" -> tr("vacant");
            case "Stale ballot" -> tr("stale");
            case "Open ballot" -> tr("exists");
            case "In use" -> tr("inUse");
            case "At target" -> tr("atTarget");
            case "Cash floor" -> tr("cashFloor");
            case "Plan range" -> tr("range");
            case "Invalid number" -> tr("number");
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

    void notice(Component message) {
        status.clearAllScrollViewChildren();
        wrap(status, message.getString(), "§e", column);
    }

    private void field(String title, String value) {
        int left = Math.max(90, column / 3);
        int right = column - left;
        if (font.pixels(title) > left - 6 || font.pixels(value) > right) {
            wrap(rows, title, "§b", column);
            wrap(rows, value, "", column);
            return;
        }
        var line = row(17);
        var label = new Label().setValue(Component.literal("§b" + title));
        label.layout(s -> s.width(left));
        line.addChild(label);
        if (value.matches("[-0-9. %/]+")) {
            line.addChild(new UIElement().layout(s -> s.width(right - font.pixels(value))));
        }
        line.addChild(new Label().setValue(Component.literal(value)));
        rows.addScrollViewChild(line);
    }

    void wrap(ScrollerView target, String text, String color, int limit) {
        for (String remaining = text; !remaining.isEmpty();) {
            int end = 0;
            while (end < remaining.length()) {
                int next = remaining.offsetByCodePoints(end, 1);
                if (end != 0 && font.pixels(remaining.substring(0, next)) > limit) break;
                end = next;
            }
            var line = row(14);
            line.addChild(new Label().setValue(Component.literal(color + remaining.substring(0, end))));
            target.addScrollViewChild(line);
            remaining = remaining.substring(end);
        }
    }


    void commerce() {
        if(busy) return;
        page=10;
        pending=null;
        data="";
        desk.reset();
        render();
        refresh();
    }
}

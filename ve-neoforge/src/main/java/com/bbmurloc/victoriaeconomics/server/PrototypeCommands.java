package com.bbmurloc.victoriaeconomics.server;

import com.bbmurloc.victoriaeconomics.accounting.Money;
import com.bbmurloc.victoriaeconomics.prototype.Prototype;
import com.bbmurloc.victoriaeconomics.prototype.Prototype.Action;
import com.bbmurloc.victoriaeconomics.prototype.PrototypeRepository.Share;
import com.bbmurloc.victoriaeconomics.prototype.Scenario.Sector;
import com.bbmurloc.victoriaeconomics.time.EconomicScheduler.Execution;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.logging.LogUtils;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.common.util.FakePlayer;

import static com.bbmurloc.victoriaeconomics.prototype.Prototype.coins;
import static com.bbmurloc.victoriaeconomics.prototype.Scenario.*;

final class PrototypeCommands {
    private PrototypeCommands() {}

    // Only the explicitly enabled prototype world may use local test identities.
    static boolean allowsSession(MinecraftServer server) {
        return server.usesAuthentication() || allowsLocalSession(
                server.getLocalIp(), server.getPlayerList().isUsingWhitelist());
    }

    static boolean allowsLocalSession(String bind, boolean whitelist) {
        return whitelist && ("127.0.0.1".equals(bind) || "::1".equals(bind));
    }

    @FunctionalInterface
    private interface Request {
        String run(Prototype p, Execution tx, UUID caller);
    }

    static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        var root = Commands.literal("vep").executes(ctx -> {
            ctx.getSource().sendSuccess(() -> Component.literal("""
                    §6VE 0.22 | §f/vep ui §7经济管理 (V)
                    §f/vep wage 企业号 1-5\n                    §f/vep init §7服主建场景   §f/vep status §7资金与就业
                    §f/vep join §7领取一次性测试资本（登录自动尝试）
                    §f/vep farm show §7农场   §f/vep bakery show §7面包厂
                    §7企业子命令 start / stop / price 单价 / raise / invest
                    §7dividend 每股金额 流水号 · 面包厂另有 limit 限价 / buy 最高单价 流水号"""), false);
            return 1;
        });
        root.then(Commands.literal("wage")
                .then(Commands.argument("firm", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1,FIRMS))
                .then(Commands.argument("level", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1,5))
                .executes(ctx -> {
                    int firm = ctx.getArgument("firm", Integer.class);
                    int level = ctx.getArgument("level", Integer.class);
                    UUID request = UUID.randomUUID();
                    return submit(ctx,(p,tx,player) -> p.wage(tx,player,firm,level,request));
                }))));
        root.then(Commands.literal("ui").executes(ctx -> {
            var source = ctx.getSource();
            var player = source.getPlayerOrException();
            if (source.source != player || player instanceof FakePlayer || !allowsSession(source.getServer())
                    || !net.neoforged.fml.ModList.get().isLoaded("ldlib2")) return reject(source, "需要本人和 finance 配置");
            return EconomyWindow.open(player) ? 1 : 0;
        }));
        root.then(Commands.literal("depths").requires(source -> source.hasPermission(2))
                .executes(ctx -> reportDepths(ctx.getSource(),0))
                .then(Commands.argument("generation",com.mojang.brigadier.arguments.IntegerArgumentType.integer(1))
                        .executes(ctx -> reportDepths(ctx.getSource(),ctx.getArgument("generation",Integer.class)))));
        root.then(Commands.literal("rebuild").requires(s -> s.hasPermission(2) && allowsLocalSession(
                        s.getServer().getLocalIp(),s.getServer().getPlayerList().isUsingWhitelist()))
                .executes(ctx -> submit(ctx,(p,tx,player) -> "不可逆！旧图归档，落子不退，取消本场竞拍。确认请执行 /vep rebuild confirm "
                        + p.research(tx,player).view(player).map().version()))
                .then(Commands.literal("confirm").then(Commands.argument("version",
                        com.mojang.brigadier.arguments.LongArgumentType.longArg(1)).executes(ctx -> {
                    var source = ctx.getSource();
                    boolean op = source.getServer().getPlayerList().isOp(source.getPlayerOrException().getGameProfile());
                    long version = ctx.getArgument("version",Long.class);
                    return submit(ctx,(p,tx,player) -> p.research(tx,player).rebuild(tx,player,op,version));
                }))));
        root.then(Commands.literal("init").requires(s -> s.hasPermission(2))
                .executes(ctx -> {
                    var source = ctx.getSource();
                    boolean op = source.getServer().getPlayerList().isOp(source.getPlayerOrException().getGameProfile());
                    return submit(ctx, (p, tx, player) -> p.initialize(tx, player, op));
                }));
        root.then(Commands.literal("status").executes(ctx -> submit(ctx, PrototypeCommands::status)));
        root.then(Commands.literal("join").executes(ctx -> submit(ctx, Prototype::join)));
        root.then(Commands.literal("invite").then(Commands.argument("name", StringArgumentType.word()).executes(ctx -> {
            var source = ctx.getSource();
            var target = source.getServer().getPlayerList().getPlayerByName(StringArgumentType.getString(ctx, "name"));
            if (target == null || target instanceof FakePlayer) return reject(source, "请指定在线的真实玩家");
            UUID invited = target.getUUID();
            return submit(ctx, (p, tx, player) -> p.invite(tx, player, invited));
        })));
        for (Sector sector : DEMO) {
            var firm = Commands.literal(sector.name().toLowerCase(Locale.ROOT));
            firm.then(Commands.literal("show").executes(ctx -> submit(ctx,
                    (p, tx, player) -> {
                        var r = p.report(tx, player, sector);
                        if (r.mine().units() == 0 && !player.equals(p.manager(r.firm())))
                            return "请通过商品市场查看公开报价";
                        return show(r, tx.at().tick());
                    })));
            for (Action action : Action.values()) {
                if (sector == Sector.FARM && (action == Action.BUY || action == Action.LIMIT)) continue;
                var command = Commands.literal(action.name().toLowerCase(Locale.ROOT));
                switch (action) {
                    case BUY, DIVIDEND -> command.then(Commands.argument("amount", StringArgumentType.word())
                            .then(Commands.argument("ticket", StringArgumentType.word())
                                    .executes(ctx -> priced(ctx, sector, action, StringArgumentType.getString(ctx, "ticket")))));
                    case PRICE, LIMIT -> command.then(Commands.argument("amount", StringArgumentType.word())
                            .executes(ctx -> priced(ctx, sector, action, null)));
                    default -> command.executes(ctx -> {
                        UUID request = UUID.randomUUID();
                        return submit(ctx, (p, tx, player) -> p.act(tx, player, sector, action, 0, request));
                    });
                }
                firm.then(command);
            }
            root.then(firm);
        }
        dispatcher.register(root);
    }

    private static int priced(CommandContext<CommandSourceStack> ctx, Sector sector, Action action, String ticket)
            throws CommandSyntaxException {
        if (ticket != null && !ticket.matches("[A-Za-z0-9_-]{1,32}")) return reject(ctx.getSource(), "流水号限 1～32 位字母、数字、_、-");
        UUID request = ticket == null ? UUID.randomUUID()
                : UUID.nameUUIDFromBytes(("p01/" + sector + "/" + ticket).getBytes(StandardCharsets.UTF_8));
        String amount = StringArgumentType.getString(ctx, "amount");
        return submit(ctx, (p, tx, player) -> p.act(tx, player, sector, action, Money.parse(amount).minor(), request));
    }

    private static int submit(CommandContext<CommandSourceStack> ctx, Request request) throws CommandSyntaxException {
        var source = ctx.getSource();
        ServerPlayer player = source.getPlayerOrException();
        var server = source.getServer();
        UUID id = player.getUUID();
        if (source.source != player || player instanceof FakePlayer || server.getPlayerList().getPlayer(id) != player)
            return reject(source, "需要本人在线操作");
        if (!allowsSession(server)) return reject(source, "离线原型仅限回环地址且须开启白名单");
        var ready = ServerDatabaseLifecycle.economy();
        if (ready == null || !ready.isDone() || ready.isCompletedExceptionally()) return reject(source, "经济系统尚未就绪");
        var app = ready.getNow(null);
        if (app.prototype() == null) return reject(source, "当前世界未启用原型");
        app.runtime().submit(tx -> request.run(app.prototype(), tx, id)).whenComplete((result, error) ->
                server.execute(() -> {
                    if (server.getPlayerList().getPlayer(id) != player) return;
                    if (error == null) {
                        source.sendSuccess(() -> Component.literal(result.result()), false);
                    } else {
                        var cause = error instanceof java.util.concurrent.CompletionException ? error.getCause() : error;
                        if (cause instanceof IllegalArgumentException || cause instanceof ArithmeticException) {
                            reject(source, cause.getMessage());
                        } else {
                            LogUtils.getLogger().error("Prototype request failed", cause);
                            reject(source, "请求未确认，请核验日志和资产状态后再试");
                        }
                    }
                }));
        return 1;
    }

    private static int reject(CommandSourceStack source, String message) {
        source.sendFailure(Component.literal("VE · " + message));
        return 0;
    }

    private static String status(Prototype p, Execution tx, UUID player) {
        var m = p.market(tx, player);
        var r = m.region();
        return "§6平原区 §7· 经济刻 " + m.tick() + " · 下一轮 " + (r.tick() + PERIOD)
                + "\n§f个人可用 " + coins(m.wallet()) + "  居民余额 " + coins(m.residents())
                + "\n就业 " + m.employed() + "/" + STAFF + "  上轮实付工资 " + coins(r.income())
                + "\n上轮面包消费 " + r.purchased() + "/" + DEMAND + "  实付 " + coins(r.spending())
                + "\n§7查看企业 /vep farm show 或 /vep bakery show";
    }

    private static String show(Prototype.Report r, long now) {
        var f = r.firm();
        var c = f.costs();
        var p = f.plan();
        var b = r.batch();
        long units = r.shares().stream().mapToLong(Share::units).sum();
        long capital = r.shares().stream().mapToLong(Share::capital).sum();
        long paid = r.shares().stream().mapToLong(Share::dividends).sum();
        return "§6" + f.sector.label + " §7" + f.asset + " · " + p.reason()
                + (b == null ? "" : " · 剩余 " + Math.max(0, b.due() - now) + " 刻，" + b.workers() + " 人")
                + "\n§f单价 " + coins(p.quote()) + (f.sector == Sector.BAKERY ? "  采购上限 " + coins(p.ceiling()) : "")
                + "  小麦 " + r.wheat() + "  面包 " + r.bread()
                + "\n现金 " + coins(r.cash().total()) + "  预留 " + coins(r.cash().reserved())
                + "  可用 " + coins(r.cash().available())
                + "\n累计销售 " + coins(c.revenue()) + "  销售成本 " + coins(c.cogs()) + "  盈余 " + coins(c.profit())
                + "\n实付工资 " + coins(c.wages()) + "  采购 " + coins(c.purchases()) + "  经营净现金 " + coins(c.operatingCash())
                + "\n实缴 " + coins(capital) + "  已分 " + coins(paid) + "  可分 " + coins(r.distributable())
                + "\n§b我的股份 " + r.mine().units() + "/" + units + "  出资 " + coins(r.mine().capital())
                + "  累计所得 " + coins(r.mine().dividends())
                + (p.offering() ? "\n§e本轮认购 " + NEW_UNITS + " 股 × " + coins(ISSUE_PRICE) + "，认购后共 " + (units + NEW_UNITS) + " 股" : "");
    }

    private static int reportDepths(CommandSourceStack source,int generation) {
        String status=Expedition.admin(source.getServer(),generation);
        source.sendSuccess(()->Component.literal(status),false);
        return 1;
    }
}

package com.bbmurloc.victoriaeconomics.server;

import com.bbmurloc.victoriaeconomics.accounting.Accounting;
import com.bbmurloc.victoriaeconomics.accounting.Money;
import com.bbmurloc.victoriaeconomics.actor.ActorService;
import com.bbmurloc.victoriaeconomics.actor.ActorService.*;
import com.bbmurloc.victoriaeconomics.goods.GoodsCatalog;
import com.bbmurloc.victoriaeconomics.inventory.Inventory;
import com.bbmurloc.victoriaeconomics.item.ItemTransfers;
import com.bbmurloc.victoriaeconomics.item.PracticalItemConversion;
import com.bbmurloc.victoriaeconomics.persistence.sqlite.*;
import com.bbmurloc.victoriaeconomics.prototype.Prototype;
import com.bbmurloc.victoriaeconomics.settlement.Settlement;
import com.bbmurloc.victoriaeconomics.time.EconomicRuntime;
import com.bbmurloc.victoriaeconomics.time.EconomicScheduler.Execution;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.logging.LogUtils;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.RejectedExecutionException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.common.util.FakePlayer;

/** Server-only authenticated entry to internal economics. */
final class M1Commands {
    private M1Commands() {}

    record Application(EconomicRuntime runtime, ActorService actors, Accounting accounts, Inventory stock, Settlement trades,
                       GoodsCatalog goods, PracticalItemConversion items, SqliteItemTransfers itemRecords, Prototype prototype) {}

    record Ledger(ActorService actors, Accounting accounts, Inventory stock, Settlement trades,
                  GoodsCatalog goods, Prototype prototype) {}

    static Ledger assemble(SqliteDatabase database, boolean prototype) {
        // Registry reads happen on the server thread and the completed catalog is immutable.
        java.util.function.Predicate<String> supported = key -> {
            var id = ResourceLocation.parse(key);
            if (!BuiltInRegistries.ITEM.containsKey(id)) return false;
            var stack = BuiltInRegistries.ITEM.get(id).getDefaultInstance();
            return !stack.isEmpty() && stack.getMaxStackSize() > 1 && !stack.isDamageableItem()
                    && stack.getComponentsPatch().isEmpty() && !stack.has(DataComponents.CONTAINER)
                    && !stack.has(DataComponents.BUNDLE_CONTENTS) && !stack.has(DataComponents.CHARGED_PROJECTILES);
        };
        var goods = prototype ? GoodsCatalog.prototype(supported) : GoodsCatalog.load(supported);
        var actors = new ActorService(new SqliteActors(database));
        var account = new Accounting(actors, new SqliteAccounting(database), prototype);
        var stock = new Inventory(actors, goods, new SqliteInventory(database));
        var trades = new Settlement(actors, account, stock, goods, new SqliteSettlement(database));
        var scenario = prototype ? new Prototype(new SqlitePrototype(database,true), actors, account, stock, trades, ProductionSites::valid,CityProtection::survey) : null;
        return new Ledger(actors, account, stock, trades, goods, scenario);
    }

    static CompletableFuture<Application> initialize(SqliteDatabase database, EconomicRuntime runtime, Ledger ledger) {
        var actors = ledger.actors();
        var account = ledger.accounts();
        var goods = ledger.goods();
        var stock = ledger.stock();
        var bootstrap = bootstrap();
        return runtime.ready().thenCompose(unused -> runtime.submit(tx -> {
            new SqliteGoods(database).initialize(goods);
            var custodian = actors.register(tx, SystemUse.REGISTRATION, Kind.PUBLIC_INSTITUTION,
                    "m1/public-depot", "Approved M1 public depot", named("m1/public-depot"));
            var depot = stock.initialize(custodian.id());
            if (bootstrap != null) account.bootstrap(tx, bootstrap);
            var records = new SqliteItemTransfers(database);
            var items = new ItemTransfers(depot.id(), actors, stock, goods, records);
            return new Application(runtime, actors, account, stock, ledger.trades(), goods,
                    new PracticalItemConversion(runtime, items), records, ledger.prototype());
        })).thenApply(receipt -> receipt.result());
    }

    private static Accounting.Bootstrap bootstrap() {
        String key = System.getProperty("ve.m1.bootstrap.key");
        String source = System.getProperty("ve.m1.bootstrap.publicSource");
        String amount = System.getProperty("ve.m1.bootstrap.minor");
        if (key == null && source == null && amount == null) return null;
        if (key == null || source == null || amount == null) {
            throw new IllegalArgumentException("Supply all three public-funds bootstrap settings or none");
        }
        return new Accounting.Bootstrap(key,source,Long.parseLong(amount));
    }

    static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        var root = Commands.literal("ve_economy")
                .executes(ctx -> {
                    ctx.getSource().sendSuccess(() -> Component.literal(
                            "VE commands: open, balance, transfer, stock, offer, offers, accept, cancel, decline. See the M1 guide."), false);
                    return 1;
                });
        add(root,"open",1,(app,tx,player,args) -> {
            UUID request=uuid(args,0);
            var actor=app.actors().personal(tx,player,request);
            var account=app.accounts().open(tx,player,actor.id(),request);
            return "Actor " + actor.id() + ", account " + account.id() + ", minor units " + account.total();
        });
        add(root,"balance",1,(app,tx,player,a) -> app.accounts().query(player,uuid(a,0)).toString());
        add(root,"transfer",4,(app,tx,player,a) -> {
            app.accounts().transfer(tx,player,uuid(a,0),uuid(a,1),Money.parse(a[2]).minor(),uuid(a,3));
            return "Transfer committed";
        });
        add(root,"stock",2,(app,tx,player,a) -> app.stock().query(player,
                new Inventory.Key(uuid(a,0),app.stock().depot().id(),a[1])).toString());
        add(root,"offer",6,(app,tx,player,a) -> app.trades().offer(tx,player,uuid(a,0),uuid(a,1),
                a[2],Long.parseLong(a[3]),Money.parse(a[4]),uuid(a,5)).toString());
        add(root,"offers",3,(app,tx,player,a) -> app.trades().offers(player,uuid(a,0),
                Integer.parseInt(a[1]),Long.parseLong(a[2])).toString());
        add(root,"accept",3,(app,tx,player,a) -> "Settlement " + app.trades().accept(tx,player,uuid(a,0),uuid(a,1),uuid(a,2)));
        add(root,"cancel",3,(app,tx,player,a) -> app.trades().close(tx,player,uuid(a,0),uuid(a,1),false,uuid(a,2)).toString());
        add(root,"decline",3,(app,tx,player,a) -> app.trades().close(tx,player,uuid(a,0),uuid(a,1),true,uuid(a,2)).toString());
        dispatcher.register(root);
    }

    private static void add(com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> root,
                            String name, int length, Action action) {
        root.then(Commands.literal(name).then(Commands.argument("arguments",StringArgumentType.greedyString()).executes(ctx -> {
            var source=ctx.getSource();
            var player=source.getPlayerOrException();
            var server=source.getServer();
            UUID identity=player.getUUID();
            // Command redirects can change the selected entity without changing the originating source.
            if (source.source != player || !server.usesAuthentication() || player instanceof FakePlayer
                    || server.getPlayerList().getPlayer(identity)!=player) {
                source.sendFailure(Component.literal("An authenticated online player is required."));
                return 0;
            }
            var loaded=ServerDatabaseLifecycle.economy();
            String raw=StringArgumentType.getString(ctx,"arguments");
            String[] args=raw.trim().split("\\s+");
            if (args.length!=length || raw.length()>256) {
                source.sendFailure(Component.literal("Invalid number or size of arguments."));
                return 0;
            }
            if (loaded==null || !loaded.isDone() || loaded.isCompletedExceptionally()) {
                source.sendFailure(Component.literal("The economic ledger is unavailable."));
                return 0;
            }
            var application=loaded.getNow(null);
            application.runtime().submit(tx -> action.run(application,tx,identity,args)).whenComplete((result,failure) ->
                    server.execute(() -> {
                        if (server.getPlayerList().getPlayer(identity)!=player) return;
                        if (failure==null) {
                            source.sendSuccess(() -> Component.literal(result.result()),false);
                            return;
                        }
                        Throwable cause=failure instanceof java.util.concurrent.CompletionException ? failure.getCause() : failure;
                        if (cause instanceof IllegalArgumentException || cause instanceof ArithmeticException
                                || cause instanceof RejectedExecutionException) {
                            source.sendFailure(Component.literal("Economic request rejected: " + cause.getMessage()));
                        } else {
                            LogUtils.getLogger().error("Economic operation failed",cause);
                            source.sendFailure(Component.literal("Economic operation failed. Check the server log before retrying."));
                        }
                    }));
            return 1;
        })));
    }

    private static UUID uuid(String[] args,int index) { return UUID.fromString(args[index]); }
    private static UUID named(String text) { return UUID.nameUUIDFromBytes(text.getBytes(StandardCharsets.UTF_8)); }

    @FunctionalInterface
    private interface Action {
        String run(Application application,Execution tx,UUID player,String[] args);
    }
}

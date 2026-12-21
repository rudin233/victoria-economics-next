package com.bbmurloc.victoriaeconomics.server;

import com.bbmurloc.victoriaeconomics.VictoriaEconomics;
import com.bbmurloc.victoriaeconomics.persistence.sqlite.SqliteDatabase;
import com.bbmurloc.victoriaeconomics.persistence.sqlite.SqliteEconomicTimeStore;
import com.bbmurloc.victoriaeconomics.persistence.sqlite.SqliteGoods;
import com.bbmurloc.victoriaeconomics.prototype.Prototype;
import com.bbmurloc.victoriaeconomics.time.EconomicCalendar;
import com.bbmurloc.victoriaeconomics.time.EconomicRuntime;
import com.bbmurloc.victoriaeconomics.time.EconomicScheduler;
import com.mojang.logging.LogUtils;
import java.util.Map;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;

@EventBusSubscriber(modid = VictoriaEconomics.MOD_ID, value = Dist.DEDICATED_SERVER)
public final class ServerDatabaseLifecycle {
    private static SqliteDatabase database;
    private static EconomicRuntime clock;
    private static boolean prototype;
    private static java.util.concurrent.CompletableFuture<M1Commands.Application> economy;

    static java.util.concurrent.CompletableFuture<M1Commands.Application> economy() {
        return economy;
    }

    private ServerDatabaseLifecycle() {}

    @SubscribeEvent
    public static void open(ServerAboutToStartEvent event) {
        if (!event.getServer().isDedicatedServer()) {
            return;
        }
        if (database != null) {
            throw new IllegalStateException("VE server database is already open");
        }
        var path = event.getServer().getWorldPath(LevelResource.ROOT)
                .resolve("victoria_economics").resolve("ve-economy.sqlite");
        prototype = "0.22".equals(System.getProperty("ve.prototype"));
        if (!prototype && System.getProperty("ve.prototype") != null) {
            throw new IllegalStateException("Unsupported prototype. Keep archived worlds with their matching JAR.");
        }
        if (prototype && (!PrototypeCommands.allowsLocalSession(event.getServer().getLocalIp(),event.getServer().getPlayerList().isUsingWhitelist())
                || !"ve-prototype-022".equals(path.toAbsolutePath().normalize().getParent().getParent().getFileName().toString())
                || Boolean.getBoolean("ve.m1.items.acceptance")
                || System.getProperty("ve.m1.bootstrap.key") != null
                || System.getProperty("ve.m1.bootstrap.publicSource") != null
                || System.getProperty("ve.m1.bootstrap.minor") != null)) {
            throw new IllegalStateException("Prototype 0.22 needs isolated ve-prototype-022 and no M1 overrides. "
                    + "Local offline tests require server-ip=127.0.0.1 or ::1 and white-list=true.");
        }
        database = prototype ? SqliteDatabase.openPrototype(path) : SqliteDatabase.open(path);
        LogUtils.getLogger().info("Victoria Economics database ready at {} (WAL, FULL, busy timeout 5000 ms)", path);
    }

    @SubscribeEvent
    public static void startClock(ServerStartedEvent event) {
        if (event.getServer().isDedicatedServer() && database != null) {
            if (prototype) { CityProtection.open(event.getServer()); Expedition.open(event.getServer()); }
            var ledger = M1Commands.assemble(database, prototype);
            var store = new SqliteGoods(database);
            Map<String, EconomicScheduler.Handler> handlers = prototype
                    ? Map.of(Prototype.CYCLE, new EconomicScheduler.Handler(1, (tx, occurrence) -> {
                        // Recovery can precede command readiness. Check the frozen catalog before replay as well.
                        store.initialize(ledger.goods());
                        return ledger.prototype().handler().work().apply(tx, occurrence);
                    })) : Map.of();
            var scheduler = new EconomicScheduler(database, new SqliteEconomicTimeStore(database), handlers);
            var running = new EconomicRuntime(scheduler, database::dispatchEconomicPump,
                    EconomicCalendar.DEFAULT, EconomicRuntime.Options.REALTIME, System::nanoTime);
            clock = running;
            try {
                boolean itemAcceptance = PlayerItemCommands.acceptanceEntry(event.getServer()).isPresent();
                economy = M1Commands.initialize(database, running, ledger);
                economy.whenComplete((application, failure) -> {
                    if (failure == null) {
                        LogUtils.getLogger().info("Victoria Economics M1 ledger ready; world item conversion acceptance enabled: {}",
                                itemAcceptance);
                    } else {
                        LogUtils.getLogger().error("Victoria Economics M1 ledger initialization failed", failure);
                    }
                });
            } catch (RuntimeException failure) {
                LogUtils.getLogger().error("Victoria Economics M1 ledger disabled by startup validation", failure);
            }
            running.ready().whenComplete((ignored, failure) -> {
                if (failure == null) {
                    LogUtils.getLogger().info("Victoria Economics clock ready: {}", running.snapshot());
                }
            });
            running.termination().exceptionally(failure -> {
                LogUtils.getLogger().error("Victoria Economics clock failed; economic writes are closed", failure);
                return null;
            });
        }
    }

    @SubscribeEvent
    public static void registerDiagnostics(RegisterCommandsEvent event) {
        if (!"0.22".equals(System.getProperty("ve.prototype"))) M1Commands.register(event.getDispatcher());
        if ("0.22".equals(System.getProperty("ve.prototype"))) PrototypeCommands.register(event.getDispatcher());
        PlayerItemCommands.register(event.getDispatcher());
        event.getDispatcher().register(Commands.literal("ve_time_status")
                .requires(source -> source.hasPermission(2))
                .executes(context -> {
                    var running = clock;
                    if (running == null) {
                        context.getSource().sendFailure(Component.literal("Victoria Economics clock is unavailable."));
                        return 0;
                    }
                    var snapshot = running.snapshot();
                    context.getSource().sendSuccess(() -> Component.literal(snapshot.toString()), false);
                    return 1;
                }));
    }

    @SubscribeEvent
    public static void close(ServerStoppingEvent event) {
        if (event.getServer().isDedicatedServer() && database != null) {
            var opened = database;
            var running = clock;
            database = null;
            clock = null;
            economy = null;
            CityProtection.clear();
            Expedition.clear();
            ProductionSites.clear();
            try (opened; running) {
                // Resources close in reverse order: stop clock intake before closing the ledger.
            }
            if (running != null) {
                LogUtils.getLogger().info("Victoria Economics clock stopped: {}", running.snapshot());
            }
            LogUtils.getLogger().info("Victoria Economics database closed");
        }
    }
}

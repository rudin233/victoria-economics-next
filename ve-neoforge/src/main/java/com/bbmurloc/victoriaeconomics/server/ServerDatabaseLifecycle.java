package com.bbmurloc.victoriaeconomics.server;

import com.bbmurloc.victoriaeconomics.VictoriaEconomics;
import com.bbmurloc.victoriaeconomics.persistence.sqlite.SqliteDatabase;
import com.bbmurloc.victoriaeconomics.persistence.sqlite.SqliteEconomicTimeStore;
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
        database = SqliteDatabase.open(path);
        LogUtils.getLogger().info("Victoria Economics database ready at {} (WAL, FULL, busy timeout 5000 ms)", path);
    }

    @SubscribeEvent
    public static void startClock(ServerStartedEvent event) {
        if (event.getServer().isDedicatedServer() && database != null) {
            var scheduler = new EconomicScheduler(database, new SqliteEconomicTimeStore(database), Map.of());
            var running = new EconomicRuntime(scheduler, database::dispatchEconomicPump,
                    EconomicCalendar.DEFAULT, EconomicRuntime.Options.REALTIME, System::nanoTime);
            clock = running;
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

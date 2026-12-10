package com.bbmurloc.victoriaeconomics.server;

import com.bbmurloc.victoriaeconomics.VictoriaEconomics;
import com.bbmurloc.victoriaeconomics.persistence.sqlite.SqliteDatabase;
import com.mojang.logging.LogUtils;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;

@EventBusSubscriber(modid = VictoriaEconomics.MOD_ID, value = Dist.DEDICATED_SERVER)
public final class ServerDatabaseLifecycle {
    private static SqliteDatabase database;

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
    public static void close(ServerStoppingEvent event) {
        if (event.getServer().isDedicatedServer() && database != null) {
            database.close();
            database = null;
            LogUtils.getLogger().info("Victoria Economics database closed");
        }
    }
}

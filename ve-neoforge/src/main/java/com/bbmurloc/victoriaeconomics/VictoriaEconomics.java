package com.bbmurloc.victoriaeconomics;

import com.mojang.logging.LogUtils;
import net.neoforged.fml.common.Mod;

@net.neoforged.fml.common.EventBusSubscriber(modid = VictoriaEconomics.MOD_ID)
@Mod(VictoriaEconomics.MOD_ID)
public final class VictoriaEconomics {
    public static final String MOD_ID = "victoria_economics";

    public VictoriaEconomics() {
        LogUtils.getLogger().info("Victoria Economics initialized");
    }

    @net.neoforged.bus.api.SubscribeEvent
    public static void setup(net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent event) {
        if (net.neoforged.fml.ModList.get().isLoaded("ldlib2")) {
            event.enqueueWork(() -> com.bbmurloc.victoriaeconomics.server.EconomyWindow.register());
        }
    }
}

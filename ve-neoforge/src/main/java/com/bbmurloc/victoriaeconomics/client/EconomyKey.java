package com.bbmurloc.victoriaeconomics.client;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;

@EventBusSubscriber(value = Dist.CLIENT, modid = "victoria_economics")
public final class EconomyKey {
    private static final KeyMapping KEY = new KeyMapping("vep.open", 86, "key.categories.misc");

    @SubscribeEvent
    public static void register(RegisterKeyMappingsEvent event) { event.register(KEY); }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        while (KEY.consumeClick()) {
            if (mc.player != null && mc.screen == null && mc.player.connection.getCommands().getRoot().getChild("vep") != null)
                mc.player.connection.sendCommand("vep ui");
        }
    }
}

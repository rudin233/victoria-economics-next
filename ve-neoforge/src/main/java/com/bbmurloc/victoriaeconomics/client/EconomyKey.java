package com.bbmurloc.victoriaeconomics.client;

import com.bbmurloc.victoriaeconomics.server.EconomyWindow;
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
    public static void register(RegisterKeyMappingsEvent event) {
        event.register(KEY);
        EconomyWindow.metrics = new EconomyWindow.Metrics() {
            public com.lowdragmc.lowdraglib2.gui.ui.UIElement board(
                    com.bbmurloc.victoriaeconomics.prototype.HexBoard board, java.util.UUID me,
                    java.util.Set<com.bbmurloc.victoriaeconomics.prototype.HexBoard.Cell> highlights,
                    com.bbmurloc.victoriaeconomics.prototype.HexBoard.Cell selected, int width, int height,
                    java.util.function.Consumer<com.bbmurloc.victoriaeconomics.prototype.HexBoard.Cell> click) {
                return new ResearchCanvas(board,me,highlights,selected,width,height,click);
            }
            public com.lowdragmc.lowdraglib2.gui.ui.UIElement plot(com.bbmurloc.victoriaeconomics.server.Plot plot,
                    int width,int height,java.util.function.IntConsumer click) {
                return new BusinessPlot(plot,width,height,click);
            }
            public int width() { return Minecraft.getInstance().getWindow().getGuiScaledWidth(); }
            public int height() { return Minecraft.getInstance().getWindow().getGuiScaledHeight(); }
            public int pixels(String text) { return Minecraft.getInstance().font.width(text); }
        };
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        while (KEY.consumeClick()) {
            if (mc.player != null && mc.screen == null && mc.player.connection.getCommands().getRoot().getChild("vep") != null)
                mc.player.connection.sendCommand("vep ui");
        }
    }
}

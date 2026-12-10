package com.bbmurloc.victoriaeconomics.probe;

import com.lowdragmc.lowdraglib2.gui.factory.PlayerUIMenuType;
import com.mojang.brigadier.Command;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

@Mod(AcceptanceProbe.ID)
public final class AcceptanceProbe {
    static final String ID = "ve_init08_probe";
    private static final ResourceLocation UI_ID = ResourceLocation.fromNamespaceAndPath(ID, "widget_check");

    public AcceptanceProbe() {
        PlayerUIMenuType.register(UI_ID, player -> ProbeScreen::create);
        NeoForge.EVENT_BUS.addListener(AcceptanceProbe::registerCommands);
    }

    private static void registerCommands(RegisterCommandsEvent event) {
        var root = Commands.literal("ve_init08")
                .then(Commands.literal("ui").executes(context -> {
                    var player = context.getSource().getPlayerOrException();
                    return PlayerUIMenuType.openUI(player, UI_ID) ? Command.SINGLE_SUCCESS : 0;
                }));
        var map = Commands.literal("map").requires(source -> source.hasPermission(2));
        for (String operation : new String[]{"seed", "move", "clear"}) {
            map.then(Commands.literal(operation).executes(context -> {
                var source = context.getSource();
                if (!ModList.get().isLoaded("squaremap") || !source.getServer().isDedicatedServer()) {
                    source.sendFailure(Component.literal("Squaremap probe needs the isolated dedicated map instance."));
                    return 0;
                }
                return SquaremapProbe.apply(source, operation);
            }));
        }
        event.getDispatcher().register(root.then(map));
    }
}

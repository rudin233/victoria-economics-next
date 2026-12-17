package com.bbmurloc.victoriaeconomics.probe.yawp;

import com.mojang.logging.LogUtils;
import de.z0rdak.yawp.api.core.RegionManager;
import de.z0rdak.yawp.core.region.IProtectedRegion;
import de.z0rdak.yawp.platform.event.NeoForgeFlagEvent;
import de.z0rdak.yawp.platform.event.NeoForgeRegionEvent;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.ICancellableEvent;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.slf4j.Logger;

@Mod(value = "ve_init08_yawp_probe", dist = Dist.DEDICATED_SERVER)
public final class YawpAcceptanceProbe {
    private static final Logger LOGGER = LogUtils.getLogger();

    public YawpAcceptanceProbe() {
        var bus = NeoForge.EVENT_BUS;
        bus.addListener(EventPriority.LOWEST, true, NeoForgeRegionEvent.Create.class, YawpAcceptanceProbe::region);
        bus.addListener(EventPriority.LOWEST, true, NeoForgeRegionEvent.Remove.class, YawpAcceptanceProbe::region);
        bus.addListener(EventPriority.LOWEST, true, NeoForgeRegionEvent.UpdateArea.class, YawpAcceptanceProbe::region);
        bus.addListener(EventPriority.LOWEST, true, NeoForgeRegionEvent.Rename.class, YawpAcceptanceProbe::region);
        bus.addListener(EventPriority.LOWEST, true, NeoForgeFlagEvent.Add.class, YawpAcceptanceProbe::flag);
        bus.addListener(EventPriority.LOWEST, true, NeoForgeFlagEvent.Remove.class, YawpAcceptanceProbe::flag);
        bus.addListener(EventPriority.LOWEST, true, NeoForgeFlagEvent.UpdateFlagMessage.class, YawpAcceptanceProbe::flag);
        bus.addListener(YawpAcceptanceProbe::registerQuery);
        LOGGER.info("[VE-YAWP-PROBE] listeners registered");
    }

    private static void region(NeoForgeRegionEvent event) {
        String detail = "";
        if (event instanceof NeoForgeRegionEvent.Rename rename) {
            detail = rename.getOldName() + " -> " + rename.getNewName();
        }
        log("Region." + event.getClass().getSimpleName(), event.getRegion(), event.getPlayer(),
                event.isCanceled(), detail);
    }

    private static void flag(NeoForgeFlagEvent event) {
        var flag = event.getFlag();
        log("Flag." + event.getClass().getSimpleName(), event.getRegion(), event.getPlayer(),
                event instanceof ICancellableEvent cancellable && cancellable.isCanceled(),
                flag.getName() + " state=" + flag.getState());
    }

    private static void log(String event, IProtectedRegion region, ServerPlayer player, boolean canceled, String detail) {
        var server = ServerLifecycleHooks.getCurrentServer();
        LOGGER.info("[VE-YAWP-PROBE] event={} dim={} region={} actor={} thread={} serverThread={} canceledAtListener={} detail={}",
                event, region.getDim(), region.getName(),
                player == null ? "non-player" : player.getGameProfile().getName(),
                Thread.currentThread().getName(), server == null ? "unavailable" : server.isSameThread(), canceled, detail);
    }

    private static void registerQuery(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("ve_yawp_probe")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("at")
                        .then(Commands.argument("pos", BlockPosArgument.blockPos()).executes(context -> {
                            var source = context.getSource();
                            var dimension = source.getLevel().dimension();
                            var pos = BlockPosArgument.getBlockPos(context, "pos");
                            var api = RegionManager.get().getDimRegionApi(dimension);
                            String result = api.map(regionApi -> {
                                var candidates = regionApi.getRegionsAt(pos).stream()
                                        .map(region -> region.getName() + "@" + region.getPriority()).sorted().toList();
                                var responsible = regionApi.findResponsibleRegion(pos)
                                        .map(IProtectedRegion::getName).orElse("none");
                                return "localCandidates=" + candidates + " responsible=" + responsible;
                            }).orElse("dimension data unavailable");
                            String message = "dim=" + dimension.location() + " pos=" + pos.toShortString() + " " + result;
                            LOGGER.info("[VE-YAWP-PROBE] query {}", message);
                            source.sendSuccess(() -> Component.literal(message), false);
                            return api.isPresent() ? 1 : 0;
                        }))));
    }
}

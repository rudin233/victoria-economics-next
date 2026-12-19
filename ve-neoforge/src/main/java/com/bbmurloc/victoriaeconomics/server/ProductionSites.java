package com.bbmurloc.victoriaeconomics.server;

import com.bbmurloc.victoriaeconomics.prototype.PrototypeRepository.Site;
import com.bbmurloc.victoriaeconomics.prototype.Scenario.Sector;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** World markers are ordinary player placements (including protection checks). No cross-save item transfer.
 * The writer sees only immutable observations. Missing markers cannot start or finish a batch. */
@EventBusSubscriber(modid = "victoria_economics", value = net.neoforged.api.distmarker.Dist.DEDICATED_SERVER)
public final class ProductionSites {
    private static final Map<UUID, Site> placements = new HashMap<>();
    private static List<Site> installed = List.of();
    private static volatile Set<Site> seen = Set.of();
    private static boolean polling;

    static boolean valid(Site site) { return seen.contains(site); }
    static void clear() { seen = Set.of(); placements.clear(); installed = List.of(); polling = false; }

    private static M1Commands.Application application() {
        var future = ServerDatabaseLifecycle.economy();
        if (future == null || !future.isDone() || future.isCompletedExceptionally()) return null;
        var app = future.getNow(null);
        return app.prototype() == null ? null : app;
    }

    @SubscribeEvent
    public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        var app = application();
        if (app == null || !(event.getEntity() instanceof ServerPlayer sp) || sp instanceof FakePlayer
                || !PrototypeCommands.allowsSession(sp.getServer())) return;
        UUID player = sp.getUUID();
        app.runtime().submit(tx -> app.prototype().login(tx, player)).exceptionally(error -> {
            com.mojang.logging.LogUtils.getLogger().warn("Prototype admission failed", error);
            return null;
        });
    }

    private static Sector type(net.minecraft.world.level.block.Block block) {
        if (block == Blocks.GRINDSTONE) return Sector.MINE;
        if (block == Blocks.CAMPFIRE) return Sector.PIT;
        if (block == Blocks.BLAST_FURNACE) return Sector.MILL;
        if (block == Blocks.SMITHING_TABLE) return Sector.WORKS;
        if (block == Blocks.HAY_BLOCK) return Sector.FARM;
        if (block == Blocks.SMOKER) return Sector.BAKERY;
        return null;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void place(BlockEvent.EntityPlaceEvent event) {
        if (application() == null || !(event.getEntity() instanceof ServerPlayer player) || player instanceof FakePlayer
                || player.level().dimension() != Level.OVERWORLD) return;
        var p = event.getPos();
        placements.values().removeIf(s -> pos(s).equals(p));
        var kind = type(event.getPlacedBlock().getBlock());
        if (kind != null) placements.put(player.getUUID(), new Site(p.getX(), p.getY(), p.getZ(), kind));
    }

    static Site latest(ServerPlayer player) {
        Site site = placements.get(player.getUUID());
        return site != null && player.level().dimension() == Level.OVERWORLD && !player.isSpectator()
                && player.mayBuild() && player.blockPosition().closerThan(pos(site), 7)
                && player.level().mayInteract(player, pos(site)) && matches(player.level(), site) ? site : null;
    }

    private static BlockPos pos(Site s) { return new BlockPos(s.x(), s.y(), s.z()); }

    private static boolean matches(Level world, Site site) {
        var p = pos(site);
        return world.hasChunkAt(p) && world.getWorldBorder().isWithinBounds(p)
                && !world.isOutsideBuildHeight(p.above()) && type(world.getBlockState(p).getBlock()) == site.type()
                && world.isEmptyBlock(p.above()) && world.getBlockState(p.below()).isFaceSturdy(world, p.below(), Direction.UP);
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        var app = application();
        if (app == null) return;
        var server = event.getServer();
        var good = new HashSet<Site>();
        placements.values().removeIf(s -> !matches(server.overworld(), s));
        good.addAll(placements.values());
        for (Site site : installed) {
            var level = server.overworld();
            if (!level.hasChunkAt(pos(site)) ? seen.contains(site) : matches(level, site)) good.add(site);
        }
        seen = Set.copyOf(good);
        if (polling || server.getTickCount() % 40 != 0) return;
        polling = true;
        app.runtime().submit(tx -> app.prototype().machines().stream().map(m -> m.site())
                .filter(Objects::nonNull).toList()).whenComplete((result, error) -> server.execute(() -> {
                    if (app != application()) return;
                    polling = false;
                    if (error == null) installed = result.result();
                }));
    }
}

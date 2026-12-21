package com.bbmurloc.victoriaeconomics.server;

import com.bbmurloc.victoriaeconomics.prototype.City;
import com.mojang.logging.LogUtils;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.item.BlockItem;
import net.neoforged.bus.api.*;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.*;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Deny-only projection. No persisted YAWP membership or permissive override. */
@EventBusSubscriber(modid="victoria_economics",value=net.neoforged.api.distmarker.Dist.DEDICATED_SERVER)
public final class CityProtection {
    private CityProtection() {}
    private static volatile City.Survey survey=City.Survey.CLOSED;
    private static volatile MinecraftServer server;
    private static volatile List<City.Lot> rights=List.of();
    private static volatile boolean bound,broken;
    private static boolean writing,loading;

    static City.Survey survey() { return broken?City.Survey.CLOSED:survey; }

    static void clear() {
        server=null;
        rights=List.of();
        survey=City.Survey.CLOSED;
        writing=loading=false;
    }
    static void open(MinecraftServer current) {
        clear();
        server=current;
        if(bound||broken) return;
        try {
            String base="de.z0rdak.yawp.";
            var type=Class.forName(base+"platform.event.NeoForgeFlagCheckResult").asSubclass(Event.class);
            var get=type.getMethod("getFlagCheck");
            var request=get.getReturnType();
            var flag=request.getMethod("getRegionFlag");
            var pos=request.getMethod("getTarget");
            var dim=request.getMethod("getDimension");
            var who=request.getMethod("getPlayer");
            var state=Class.forName(base+"core.flag.FlagState");
            var deny=state.getField("DENIED").get(null);
            var set=type.getMethod("setFlagState",state);
            NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST,true,type,event->{
                if(server==null) return;
                try {
                    Object check=get.invoke(event);
                    if(dim.invoke(check)!=Level.OVERWORLD) return;
                    var p=(BlockPos)pos.invoke(check);
                    if(p==null||!inside(p)) return;
                    var name=((Enum<?>)flag.invoke(check)).name();
                    switch(name) {
                        case "PLACE_BLOCKS","BREAK_BLOCKS" -> {
                            if(denied(p,(Entity)who.invoke(check))) set.invoke(event,deny);
                        }
                        case "FLUID_FLOW","PLACE_FLUIDS","EXPLOSION_BLOCK","EXPLOSION_CREEPER_BLOCK","MOB_GRIEFING",
                             "ENDERMAN_GRIEFING","CONTAINER_ACCESS","USE_BONEMEAL","TOOL_SECONDARY_USE" -> set.invoke(event,deny);
                    }
                } catch(ReflectiveOperationException|RuntimeException failure) { disable(failure); }
            });
            bound=true;
        } catch(ReflectiveOperationException|RuntimeException|LinkageError failure) { disable(failure); }
    }
    private static void disable(Throwable failure) {
        if(!broken) LogUtils.getLogger().error("City rights disabled",failure);
        broken=true;
    }
    static void begin(ServerPlayer player) {
        if(player.level().dimension()!=Level.OVERWORLD||player.isSpectator()||player.isCreative()
                ||writing||loading||rights.isEmpty()||!survey().protectedWorld()) throw new IllegalArgumentException("landConflict");
        sample(server.overworld());
        writing=true;
        rights=List.of();
    }
    static void committed(MinecraftServer current) {
        if(current!=server) return;
        writing=false;
        reload(current);
    }
    private static void reload(MinecraftServer current) {
        var future=ServerDatabaseLifecycle.economy();
        if(future==null||!future.isDone()||future.isCompletedExceptionally()||loading||writing) return;
        var app=future.getNow(null);
        loading=true;
        app.runtime().submit(tx->app.prototype().titles()).whenComplete((r,error)->current.execute(()->{
            if(current!=server) return;
            loading=false;
            if(error==null) rights=r.result();
            else LogUtils.getLogger().error("City access remains closed",error);
        }));
    }
    @SubscribeEvent public static void tick(ServerTickEvent.Post event) {
        if(server!=event.getServer()||broken||!bound||server.getTickCount()%20!=0) return;
        if(rights.isEmpty()) reload(server);
        sample(server.overworld());
    }
    private static boolean clearAt(ServerLevel level,int x,int z) {
        var floor=new BlockPos(x,79,z);
        return level.hasChunkAt(floor)&&level.getBlockState(floor).isFaceSturdy(level,floor,Direction.UP)
                &&level.isEmptyBlock(floor.above())&&level.isEmptyBlock(floor.above(2));
    }
    private static void sample(ServerLevel level) {
        long open=0;
        for(int i=0;i<36;i++) {
            int x=City.x(i)*16,z=City.z(i)*16;
            boolean clear=i!=0||clearAt(level,x+8,z-1);
            for(int j=0;j<16&&clear;j++) clear=clearAt(level,x+j,z+8)&&clearAt(level,x+8,z+j);
            if(clear) open|=1L<<i;
        }
        survey=new City.Survey(bound&&!broken,open);
    }
    private static boolean entrance(BlockPos p) { return p.getX()==-40&&p.getZ()==63; }
    private static boolean inside(BlockPos p) { return City.index(p.getX(),p.getZ())>=0||entrance(p); }
    private static boolean denied(BlockPos pos,Entity actor) {
        if(!inside(pos)) return false;
        var snapshot=rights;
        int i=City.index(pos.getX(),pos.getZ());
        return i<0||broken||!bound||snapshot.isEmpty()||!(actor instanceof ServerPlayer p)||actor instanceof FakePlayer
                ||!City.mayBuild(snapshot,i,p.getUUID());
    }
    private static boolean applies(Object level) { return server!=null&&level==server.overworld(); }

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void mine(BlockEvent.BreakEvent e) {
        if(applies(e.getLevel())&&denied(e.getPos(),e.getPlayer())) e.setCanceled(true);
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void place(BlockEvent.EntityPlaceEvent e) {
        if(!applies(e.getLevel())) return;
        if(denied(e.getPos(),e.getEntity())||e instanceof BlockEvent.EntityMultiPlaceEvent multi
                &&multi.getReplacedBlockSnapshots().stream().anyMatch(s->denied(s.getPos(),e.getEntity()))) e.setCanceled(true);
    }
    @SubscribeEvent public static void use(PlayerInteractEvent.RightClickBlock e) {
        if(!applies(e.getLevel())) return;
        var p=e.getPos();
        if(inside(p)&&(!(e.getItemStack().getItem() instanceof BlockItem)||denied(p,e.getEntity()))) e.setCanceled(true);
        else if(inside(p)) e.setUseBlock(net.neoforged.neoforge.common.util.TriState.FALSE);
    }
    @SubscribeEvent public static void push(PistonEvent.Pre e) {
        var p=e.getPos();
        if(applies(e.getLevel())&&p.getX()>=-62&&p.getX()<62&&p.getZ()>=49&&p.getZ()<174) e.setCanceled(true);
    }
    @SubscribeEvent public static void explode(ExplosionEvent.Detonate e) {
        if(applies(e.getLevel())) e.getAffectedBlocks().removeIf(CityProtection::inside);
    }
}

package com.bbmurloc.victoriaeconomics.server;

import com.bbmurloc.victoriaeconomics.prototype.Cavern;
import com.bbmurloc.victoriaeconomics.prototype.Cavern.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.sounds.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

@EventBusSubscriber(modid="victoria_economics",value=net.neoforged.api.distmarker.Dist.DEDICATED_SERVER)
public final class Expedition {
    static final ResourceKey<Level> CAVE=ResourceKey.create(Registries.DIMENSION,
            ResourceLocation.fromNamespaceAndPath("victoria_economics","depths"));
    static final BlockPos GATE=new BlockPos(0,80,0);
    private static final String RAID="ve_expedition";
    private static final Random RNG=new Random();
    private static final Set<UUID> visitors=new HashSet<>();
    private static final List<Monster> wave=new ArrayList<>();
    private static Path file;
    private static int generation,delay;
    private static long seed;
    private static boolean ready;
    private static Iterator<Map.Entry<Point,Floor>> carving;
    private static BlockPos camp() { return new BlockPos(512*generation,32,0); }
    static boolean active() { return file!=null; }
    static boolean gate(ServerPlayer p) { return p.level().dimension()==Level.OVERWORLD && near(p.blockPosition(),GATE); }
    private static boolean near(BlockPos p,BlockPos center) {
        return Math.abs(p.getX()-center.getX())<=6 && Math.abs(p.getY()-center.getY())<=5 && Math.abs(p.getZ()-center.getZ())<=6;
    }
    static String status() { return generation+" / "+(ready?"✓":"…"); }
    static String admin(MinecraftServer server,int expected) {
        if(expected>0) {
            if(!Cavern.canRotate(generation,expected,ready,visitors,server.getLevel(CAVE).players().size()))
                return "拒绝轮换，请先撤离并核对世代 "+visitors;
            begin();
        }
        return "世代 "+status()+" · 未撤离 "+visitors+" · 轮换 /vep depths "+generation;
    }
    static void clear() { file=null; visitors.clear(); wave.clear(); ready=false; carving=null; }
    static void open(MinecraftServer server) {
        clear();
        if(server.getLevel(CAVE)==null) throw new IllegalStateException("Missing isolated depths datapack");
        file=server.getWorldPath(LevelResource.ROOT).resolve("victoria_economics/depths.properties");
        delay=RNG.nextInt(3600,6001);
        if(Files.notExists(file)) {
            generation=0;
            platform(server.overworld(),GATE);
            for(int x=-12;x<=12;x+=4) for(int y=0;y<5;y++)
                server.overworld().setBlock(GATE.offset(x,y,10),Blocks.OAK_LOG.defaultBlockState(),2);
            begin();
        } else {
            var p=new Properties();
            try(var in=Files.newInputStream(file)) { p.load(in); }
            catch(IOException e) { throw new UncheckedIOException(e); }
            generation=Integer.parseInt(p.getProperty("generation"));
            seed=Long.parseLong(p.getProperty("seed"));
            for(String id:p.getProperty("members").split(",")) if(!id.isBlank()) visitors.add(UUID.fromString(id));
            ready=Boolean.parseBoolean(p.getProperty("ready"));
            if(!ready) build();
        }
    }
    private static void persist() {
        var p=new Properties();
        p.setProperty("generation",""+generation);
        p.setProperty("seed",""+seed);
        p.setProperty("ready",""+ready);
        p.setProperty("members",String.join(",",visitors.stream().map(UUID::toString).toList()));
        try {
            Path tmp=file.resolveSibling("depths.tmp");
            try(var out=Files.newOutputStream(tmp)) { p.store(out,null); }
            Files.move(tmp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        } catch(IOException e) { ready=false; throw new UncheckedIOException(e); }
    }
    private static void begin() {
        generation++;
        seed=RNG.nextLong();
        ready=false;
        persist();
        build();
    }
    private static void build() {
        carving=Cavern.plan(seed,(generation-1)%3).cells().entrySet().iterator();
    }
    private static void platform(ServerLevel level,BlockPos pos) {
        for(int x=-5;x<=5;x++) for(int z=-5;z<=5;z++) {
            var b=pos.offset(x,-1,z);
            level.setBlock(b,(x==0||z==0?Blocks.SEA_LANTERN:Blocks.POLISHED_ANDESITE).defaultBlockState(),2);
            for(int h=1;h<=4;h++) level.setBlock(b.above(h),Blocks.AIR.defaultBlockState(),2);
        }
    }
    static boolean travel(ServerPlayer p) {
        if(!ready || !p.isAlive() || p.isPassenger() || p.isSpectator() || p.isCreative()) return false;
        var server=p.getServer();
        boolean enter=gate(p);
        if(!enter && !(p.level().dimension()==CAVE && near(p.blockPosition(),camp()))) return false;
        if(enter) { visitors.add(p.getUUID()); persist(); }
        var to=enter?camp():GATE;
        p.closeContainer();
        p.teleportTo(enter?server.getLevel(CAVE):server.overworld(),to.getX()+0.5,to.getY(),0.5,-90,0);
        p.fallDistance=0;
        server.playerDataStorage.save(p);
        if(p.level().dimension()==Level.OVERWORLD) leave(p);
        return true;
    }
    private static void leave(ServerPlayer p) {
        if(visitors.remove(p.getUUID())) persist();
    }
    @SubscribeEvent public static void respawn(PlayerEvent.PlayerRespawnEvent e) {
        if(file!=null && e.getEntity() instanceof ServerPlayer p && p.level().dimension()!=CAVE) leave(p);
    }
    @SubscribeEvent public static void login(PlayerEvent.PlayerLoggedInEvent e) {
        if(file==null || !(e.getEntity() instanceof ServerPlayer p)) return;
        if(p.level().dimension()==CAVE) { visitors.add(p.getUUID()); persist(); }
        else leave(p);
    }
    private static boolean protectedArea(Level level,BlockPos pos) {
        return file!=null && (level.dimension()==CAVE ? near(pos,camp()) || Math.abs(pos.getY()-32)>3
                || Math.abs(pos.getX()-camp().getX())>130 || Math.abs(pos.getZ())>130
                : level.dimension()==Level.OVERWORLD && near(pos,GATE));
    }
    @SubscribeEvent public static void place(BlockEvent.EntityPlaceEvent e) {
        if(e.getLevel() instanceof ServerLevel l && protectedArea(l,e.getPos())) e.setCanceled(true);
    }
    @SubscribeEvent public static void mine(BlockEvent.BreakEvent e) {
        if(file==null || !(e.getLevel() instanceof ServerLevel l)) return;
        var b=e.getState().getBlock();
        if(protectedArea(l,e.getPos()) || l.dimension()!=CAVE && (b==Blocks.IRON_ORE || b==Blocks.COAL_ORE
                || b==Blocks.DEEPSLATE_IRON_ORE || b==Blocks.DEEPSLATE_COAL_ORE || b==Blocks.RAW_IRON_BLOCK))
            e.setCanceled(true);
    }
    @SubscribeEvent public static void explosion(net.neoforged.neoforge.event.level.ExplosionEvent.Detonate e) {
        if(file!=null&&e.getLevel() instanceof ServerLevel level)
            e.getAffectedBlocks().removeIf(p->protectedArea(level,p));
    }
    @SubscribeEvent public static void piston(net.neoforged.neoforge.event.level.PistonEvent.Pre e) {
        if(file==null||!(e.getLevel() instanceof ServerLevel level)) return;
        if(level.dimension()==CAVE||level.dimension()==Level.OVERWORLD&&GATE.closerThan(e.getPos(),26)) e.setCanceled(true);
    }
    @SubscribeEvent public static void hurt(LivingIncomingDamageEvent e) {
        if(file!=null && e.getEntity() instanceof ServerPlayer p && p.level().dimension()==CAVE &&
                (near(p.blockPosition(),camp()) || e.getSource().getEntity() instanceof ServerPlayer)) e.setCanceled(true);
    }
    @SubscribeEvent public static void join(EntityJoinLevelEvent e) {
        if(file!=null && e.getLevel().dimension()==CAVE && e.getEntity() instanceof Monster m &&
                (m.getTags().contains(RAID) && !wave.contains(m) || near(m.blockPosition(),camp()))) e.setCanceled(true);
    }
    @SubscribeEvent public static void tick(ServerTickEvent.Post e) {
        if(file==null) return;
        var level=e.getServer().getLevel(CAVE);
        if(carving!=null) {
            for(int i=0;i<64 && carving.hasNext();i++) {
                var entry=carving.next();
                Point point=entry.getKey();
                var pos=camp().offset(point.x(),0,point.z());
                var floor=switch(entry.getValue()) {
                    case IRON -> Blocks.IRON_ORE;
                    case COAL -> Blocks.COAL_ORE;
                    case CAMP,GUIDE -> Blocks.SEA_LANTERN;
                    default -> Blocks.STONE;
                };
                level.setBlock(pos.below(),floor.defaultBlockState(),2);
                for(int h=0;h<4;h++) level.setBlock(pos.above(h),Blocks.AIR.defaultBlockState(),2);
            }
            if(!carving.hasNext()) {
                carving=null;
                level.save(null,true,false);
                ready=true;
                persist();
            }
            return;
        }
        if(!ready) return;
        var players=level.players().stream().filter(p->p.isAlive()&&!p.isSpectator()&&!near(p.blockPosition(),camp())).toList();
        wave.removeIf(Entity::isRemoved);
        if(players.isEmpty()) {
            wave.forEach(Entity::discard);
            wave.clear();
            return;
        }
        for(var mob:wave) if(near(mob.blockPosition(),camp())) mob.discard();
        if(--delay==300) for(var p:players) {
            p.displayClientMessage(Component.translatable("vep.raid"),false);
            p.playNotifySound(SoundEvents.BELL_BLOCK,SoundSource.HOSTILE,1,1);
        }
        if(delay>0) return;
        delay=RNG.nextInt(3600,6001);
        int count=Cavern.wave(players.size(),wave.size());
        for(int i=0;i<128 && count>0;i++) {
            var p=players.get(RNG.nextInt(players.size()));
            var pos=p.blockPosition().offset(RNG.nextInt(-13,14),0,RNG.nextInt(-13,14));
            if(near(pos,camp()) || !level.hasChunkAt(pos) || level.getNearestPlayer(pos.getX(),pos.getY(),pos.getZ(),6,false)!=null
                    || !level.getBlockState(pos.below()).isSolid() || !level.isEmptyBlock(pos) || !level.isEmptyBlock(pos.above())) continue;
            Monster mob=RNG.nextBoolean()?EntityType.ZOMBIE.create(level):EntityType.SKELETON.create(level);
            if(mob==null) continue;
            mob.moveTo(pos.getX()+0.5,pos.getY(),pos.getZ()+0.5);
            if(!level.noCollision(mob)) continue;
            if(mob instanceof net.minecraft.world.entity.monster.Skeleton)
                mob.setItemSlot(EquipmentSlot.MAINHAND,new net.minecraft.world.item.ItemStack(Items.BOW));
            mob.addTag(RAID);
            mob.setTarget(p);
            wave.add(mob);
            if(level.addFreshEntity(mob)) count--; else wave.remove(mob);
        }
    }
}

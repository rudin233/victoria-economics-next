package com.bbmurloc.victoriaeconomics.server;

import com.bbmurloc.victoriaeconomics.accounting.Money;
import com.bbmurloc.victoriaeconomics.prototype.*;
import com.bbmurloc.victoriaeconomics.prototype.OreTrade.*;
import com.bbmurloc.victoriaeconomics.time.EconomicScheduler.Execution;
import java.util.*;
import java.util.concurrent.*;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelResource;
import static com.bbmurloc.victoriaeconomics.prototype.Prototype.coins;
import static com.bbmurloc.victoriaeconomics.prototype.Scenario.*;

final class Commerce {
    private Commerce() {}
    record Firm(int id,String name,Sector sector,int district,boolean mine,long price,long available,long made) {}
    record Page(long tick,String generation,Hand hand,List<Firm> firms,List<View> deals,List<Projects.View> projects,List<Freight.Edge> network,List<Industry.Board> districts,City.MapView city,String position) {}

    private static Hand sample(ServerPlayer p) {
        var stack=p.getMainHandItem();
        String good=stack.is(Items.RAW_IRON)?ORE:stack.is(Items.COAL)?COAL:"";
        return new Hand(good,p.getInventory().selected,stack.getCount(),Expedition.gate(p) &&
                p.isAlive() && !p.isCreative() && !p.isSpectator() && !p.hasDisconnected()
                && p.containerMenu.getCarried().isEmpty() && stack.getComponentsPatch().isEmpty());
    }

    static CompletableFuture<String> request(M1Commands.Application app,ServerPlayer p,String[] fields,
                                              java.util.function.BooleanSupplier current) {
        var game=app.prototype();
        var server=p.getServer();
        var who=p.getUUID();
        String[] cmd=fields[0].split(":");
        UUID request=UUID.fromString(fields[5]);
        Hand hand=sample(p);
        String gen=Expedition.status();
        String position=p.level().dimension()==Level.OVERWORLD?p.getBlockX()+","+p.getBlockZ()+
                "  ["+p.chunkPosition().x+","+p.chunkPosition().z+"]":"—";
        if(cmd.length<2) throw new IllegalArgumentException("Order terms");
        if(cmd[1].equals("travel")) {
            if(!Expedition.travel(p)) throw new IllegalArgumentException("campOnly");
            return CompletableFuture.completedFuture("");
        }
        if(cmd[1].equals("deliver")) {
            return app.runtime().submit(tx -> game.ore(tx,who).prepare(tx,num(cmd,2),integer(cmd,3),hand,request))
                    .thenCompose(receipt -> CompletableFuture.supplyAsync(()->receipt.result().map(d->
                            apply(p,d,current)).orElse(Result.UNCHANGED),server).thenCompose(result ->
                            app.runtime().submit(tx -> {
                                receipt.result().ifPresent(d -> game.ore(tx,who).finish(tx,d,result));
                                return page(game,tx,who,new Hand("",-1,0,false),gen,position);
                            }).thenApply(r->r.result())));
        }
        if(cmd[1].equals("city")) {
            if(cmd.length<6) throw new IllegalArgumentException("landConflict");
            String op=cmd[2];
            var target=op.equals("landOffer")?server.getPlayerList().getPlayerByName(fields[4]):null;
            UUID recipient=target==null||target instanceof net.neoforged.neoforge.common.util.FakePlayer?null:target.getUUID();
            CityProtection.begin(p);
            try {
                return app.runtime().submit(tx->{
                    long price=switch(op) {
                        case "landOffer" -> Money.parse(fields[2]).minor();
                        case "landAccept" -> num(cmd,6);
                        default -> 0;
                    };
                    game.city(tx,who).act(tx,op,num(cmd,3),integer(cmd,4),integer(cmd,5),
                            op.equals("bind")?Integer.parseInt(fields[1]):0,recipient,price,request);
                    return page(game,tx,who,hand,gen,position);
                }).thenApply(r->r.result()).whenComplete((r,e)->server.execute(()->CityProtection.committed(server)));
            } catch(RuntimeException error) {
                CityProtection.committed(server);
                throw error;
            }
        }
        return app.runtime().submit(tx -> {
            var ore=game.ore(tx,who);
            int firm=Integer.parseInt(fields[1]);
            switch(cmd[1]) {
                case "read" -> {}
                case "plan","fuel","erase" -> {
                    boolean erase=cmd[1].equals("erase");
                    game.industry(tx,who).publish(tx,integer(cmd,2),num(cmd,3),erase?0:Integer.parseInt(fields[3]),
                            erase?0:Integer.parseInt(fields[4]),cmd[1].equals("fuel"),request);
                }
                case "invite","cooperate","decline","disconnect21" -> game.industry(tx,who).link(tx,
                        integer(cmd,2),integer(cmd,3),num(cmd,4),num(cmd,5),num(cmd,6),cmd[1],request);
                case "direct","via" -> {
                    int supplier=Integer.parseInt(fields[4]);
                    var seller=game.companies().stream().filter(f->!f.local()&&f.number==supplier).findFirst()
                            .orElseThrow(()->new IllegalArgumentException("Order terms"));
                    if(seller.sector==Sector.WORKS||seller.plan().quote()!=num(cmd,2)
                            ||game.companies().stream().noneMatch(f->f.number==firm&&f.district!=seller.district))
                        throw new IllegalArgumentException("staleQuote");
                    game.order(tx,who,firm,supplier,Integer.parseInt(fields[3]),Money.parse(fields[2]).minor(),
                            cmd[1].equals("via"),request);
                }
                case "create" -> game.projects(tx,who).create(tx,firm,Integer.parseInt(fields[3]),
                        Integer.parseInt(fields[4]),Money.parse(fields[2]).minor(),request);
                case "pack","select","drop","pledge","approve","cancel" -> {
                    boolean pack=cmd[1].equals("pack");
                    game.projects(tx,who).act(tx,num(cmd,2),num(cmd,3),cmd[1],pack?firm:integer(cmd,4),
                            pack?Integer.parseInt(fields[3]):0,pack?Money.parse(fields[2]).minor():0,request);
                }
                case "sell" -> ore.offer(tx,hand,firm,Integer.parseInt(fields[3]),Money.parse(fields[2]).minor(),request);
                default -> {
                    boolean counter=cmd[1].equals("counter");
                    ore.reply(tx,num(cmd,2),integer(cmd,3),cmd[1],counter?Integer.parseInt(fields[3]):0,
                            counter?Money.parse(fields[2]).minor():0,request);
                }
            }
            return page(game,tx,who,hand,gen,position);
        }).thenApply(r->r.result());
    }
    static long num(String[] cmd,int i) {
        if(i>=cmd.length) throw new IllegalArgumentException("Order terms");
        return Long.parseLong(cmd[i]);
    }
    static int integer(String[] cmd,int i) { return Math.toIntExact(num(cmd,i)); }

    private static Result apply(ServerPlayer p,Deal d,java.util.function.BooleanSupplier current) {
        if(!current.getAsBoolean() || !sample(p).equals(new Hand(d.good(),d.slot(),d.original(),true)))
            return Result.UNCHANGED;
        try {
            var next=p.getMainHandItem().copy();
            next.shrink(d.units());
            var expected=next.isEmpty()?null:(CompoundTag)next.save(p.registryAccess());
            var inv=p.getInventory();
            inv.setItem(d.slot(),next.copy());
            inv.setChanged();
            p.getPersistentData().putString(PlayerItemSnapshot.MARKER,d.operation().toString());
            var server=p.getServer();
            server.playerDataStorage.save(p);
            p.inventoryMenu.broadcastChanges();
            if(ItemStack.matches(next,inv.getItem(d.slot())) && PlayerItemSnapshot.matches(
                    server.getWorldPath(LevelResource.PLAYER_DATA_DIR),p.getUUID(),d.operation(),
                    SharedConstants.getCurrentVersion().getDataVersion().getVersion(),d.slot(),expected)) return Result.VERIFIED;
        } catch(Exception error) {
            com.mojang.logging.LogUtils.getLogger().error("Ore evidence unavailable {}",d.operation(),error);
        }
        return Result.UNKNOWN;
    }
    static String page(Prototype game,Execution tx,UUID player,Hand hand,String gen,String position) {
        var firms=game.companies().stream().filter(f->!f.local()).map(f->new Firm(f.number,f.name,f.sector,
                f.district,player.equals(game.manager(f)),f.plan().quote(),game.available(f,f.sector.good),game.operations(f.number,-1).made())).toList();
        var page=new Page(tx.at().tick(),gen,hand,firms,game.ore(tx,player).list(hand),game.projects(tx,player).list(),game.network(),
                List.of(0,1,2).stream().map(i->game.industry(tx,player).board(i)).toList(),game.city(tx,player).view(),position);
        return "$"+MultiplayerForm.pack(MultiplayerForm.JSON.toJson(page));
    }
}

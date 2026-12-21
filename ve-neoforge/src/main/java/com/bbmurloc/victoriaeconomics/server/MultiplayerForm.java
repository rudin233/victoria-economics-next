package com.bbmurloc.victoriaeconomics.server;

import com.bbmurloc.victoriaeconomics.accounting.Money;
import com.bbmurloc.victoriaeconomics.prototype.*;
import com.bbmurloc.victoriaeconomics.prototype.HexBoard.*;
import com.bbmurloc.victoriaeconomics.time.EconomicScheduler.Execution;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.util.*;

/** Dedicated per-viewer projection. The secret map, future packs and sealed bid book stay in core. */
final class MultiplayerForm {
    private MultiplayerForm() {}
    static final Gson JSON = new GsonBuilder().enableComplexMapKeySerialization().create();
    record Firm(int number, String name, Scenario.Sector sector, int district, boolean mine, Research.Method method) {}
    record Snapshot(UUID me, long tick, long cash, List<Firm> firms, List<Negotiations.View> quotes,
                    Research.View research, long before) {}

    // Bound the LDLib string even on a densely occupied board. Only server snapshots are compressed.
    static String encode(Snapshot snapshot) {
        return pack(JSON.toJson(snapshot));
    }
    static String pack(String json) {
        if (json.length() < 16000) return json;
        var buffer = new java.io.ByteArrayOutputStream();
        try (var zip = new java.util.zip.DeflaterOutputStream(buffer)) {
            zip.write(json.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch (java.io.IOException failure) {
            throw new java.io.UncheckedIOException(failure);
        }
        return "!" + Base64.getEncoder().encodeToString(buffer.toByteArray());
    }

    static Snapshot decode(String value) {
        return unpack(value,Snapshot.class);
    }
    static <T> T unpack(String value,Class<T> type) {
        if (!value.startsWith("!")) return JSON.fromJson(value,type);
        var bytes = new java.io.ByteArrayInputStream(Base64.getDecoder().decode(value.substring(1)));
        try (var zip = new java.util.zip.InflaterInputStream(bytes)) {
            byte[] json = zip.readNBytes(262145);
            if (json.length > 262144) throw new IllegalArgumentException("Oversize economy snapshot");
            return JSON.fromJson(new String(json,java.nio.charset.StandardCharsets.UTF_8),type);
        } catch (java.io.IOException failure) {
            throw new java.io.UncheckedIOException(failure);
        }
    }

    static String apply(Prototype game, Execution tx, UUID player, String[] a, int firm, UUID request) {
        String[] cmd = a[0].split(":");
        boolean table = cmd[0].equals("T");
        long before = Long.MAX_VALUE;
        if (cmd.length < 2) throw new IllegalArgumentException("Order terms");
        if (table) {
            var talks = game.talks(tx,player);
            switch (cmd[1]) {
                case "read" -> before = Long.parseLong(cmd[2]);
                case "sell", "buy" -> {
                    int other = Integer.parseInt(a[4]);
                    boolean sell = cmd[1].equals("sell");
                    talks.offer(tx,player,sell?firm:other,sell?other:firm,Long.parseLong(a[3]),Money.parse(a[2]).minor(),request);
                }
                default -> {
                    var reply = Negotiations.Reply.valueOf(cmd[1]);
                    boolean counter = reply == Negotiations.Reply.COUNTER;
                    talks.reply(tx,player,Long.parseLong(cmd[2]),Integer.parseInt(cmd[3]),reply,
                            counter?Long.parseLong(a[3]):0,counter?Money.parse(a[2]).minor():0,request);
                    before = Long.parseLong(cmd[4]);
                }
            }
        } else {
            var research = game.research(tx,player);
            switch (cmd[1]) {
                case "read" -> {}
                case "bid", "withdraw" -> game.bid(tx,player,Long.parseLong(cmd[2]),Integer.parseInt(cmd[3]),
                        Integer.parseInt(cmd[4]),cmd[1].equals("bid")?Money.parse(a[2]).minor():0,request);
                case "place" -> research.place(tx,player,Long.parseLong(cmd[2]),Cell.decode(Integer.parseInt(cmd[3])),
                        Arrow.valueOf(cmd[4]),Integer.parseInt(cmd[5]),request);
                case "remove" -> research.remove(tx,player,Long.parseLong(cmd[2]),Long.parseLong(cmd[3]),
                        cmd[4].equals("confirmed"),request);
                case "assign", "use" -> research.recipe(tx,player,firm,Research.Method.valueOf(cmd[2]),
                        cmd[1].equals("assign"),request);
                default -> throw new IllegalArgumentException("Order terms");
            }
        }
        var market = game.market(tx,player);
        var firms = new ArrayList<Firm>();
        for (var f : game.companies()) {
            if (f.local()) continue;
            UUID manager = game.manager(f);
            boolean mine = player.equals(manager);
            if (manager != null && (table || mine && f.sector == Scenario.Sector.BAKERY))
                firms.add(new Firm(f.number,f.name,f.sector,f.district,mine,mine?f.method:null));
        }
        return "@" + encode(new Snapshot(player,market.tick(),market.wallet(),firms,
                table?game.talks(tx,player).list(player,before):List.of(),
                table?null:game.research(tx,player).view(player),before));
    }
}

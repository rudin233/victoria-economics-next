package com.bbmurloc.victoriaeconomics.prototype;

import com.bbmurloc.victoriaeconomics.accounting.Accounting;
import com.bbmurloc.victoriaeconomics.actor.ActorService;
import com.bbmurloc.victoriaeconomics.prototype.HexBoard.*;
import com.bbmurloc.victoriaeconomics.prototype.PrototypeRepository.Company;
import com.bbmurloc.victoriaeconomics.time.EconomicScheduler.Execution;
import java.util.*;

public final class Research {
    public enum Method {
        STANDARD(30,40,10), GRAIN(24,40,10), LABOR(30,30,10), YIELD(36,40,12);
        public final int wheat, workers, bread;
        Method(int wheat, int workers, int bread) {
            this.wheat = wheat;
            this.workers = workers;
            this.bread = bread;
        }
    }
    public record Discovery(Method method, long board, Cell goal, UUID player, long tick, long expires,
                            int firm, List<Long> path) {
        public boolean permits(int number, long now) { return now >= expires || firm == number; }
    }
    public record Board(long id, HexBoard map, Map<Cell, Method> secrets, boolean complete) {}
    public record View(HexBoard map, boolean complete, List<Discovery> discoveries, Map<Arrow,Integer> arrows,
                       ArrowAuction.View auction) {}
    public interface Port {
        Board board();
        boolean boardComplete();
        void create(Board board, long seed);
        void revise(long board, long version, boolean complete);
        void place(long board, Edge edge);
        void remove(long board, long edge, long version);
        List<Discovery> discoveries();
        void discover(Discovery discovery);
        void assign(Method method, int number);
    }

    private final PrototypeRepository store;
    private final ActorService actors;
    final ArrowAuction auction;

    Research(PrototypeRepository store, ActorService actors, Accounting money) {
        this.store = store;
        this.actors = actors;
        auction = new ArrowAuction(store,money,actors);
    }

    void initialize(Execution tx) {
        generate(tx);
        auction.begin(tx,null);
    }

    private void generate(Execution tx) {
        var random = new java.security.SecureRandom();
        var methods = new ArrayList<>(List.of(Method.GRAIN, Method.LABOR, Method.YIELD));
        store.discoveries().forEach(d -> methods.remove(d.method));
        Collections.shuffle(methods,random);
        long seed = random.nextLong();
        var tiles = HexBoard.generate(seed,methods.size());
        var secrets = new HashMap<Cell, Method>();
        tiles.forEach((cell,tile) -> {
            if (tile == Tile.GOAL) secrets.put(cell,methods.removeLast());
        });
        store.create(new Board(tx.sequence(), new HexBoard(tx.sequence(),tiles,List.of(),Set.of()),secrets,false),seed);
        tx.recordIntent("p17/map/" + tx.sequence(), Integer.toString(secrets.size()));
    }

    public View view(UUID player) {
        Board b = store.board();
        return new View(b.map,b.complete,store.discoveries(),store.arrows(player),auction.view(player));
    }

    void pulse(Execution tx) {
        if (!store.boardComplete()) auction.pulse(tx);
    }

    private Board current(long version) {
        Board b = store.board();
        if (b.complete || b.map.version() != version) throw new IllegalArgumentException("staleMap");
        return b;
    }

    public String rebuild(Execution tx, UUID player, boolean operator, long version) {
        if (!operator) throw new IllegalArgumentException("tradeAuthority");
        Board b = current(version);
        auction.cancel(tx);
        generate(tx);
        tx.recordIntent("p17/reset/" + b.id, player + "/" + version);
        return "OK";
    }

    public String place(Execution tx, UUID player, long version, Cell from, Arrow arrow, int direction, UUID request) {
        return ActorService.playerRequest(player,request).apply(tx,"p17/place",() -> {
            Board b = current(version);
            Edge edge = new Edge(tx.sequence(),player,from,arrow,direction);
            if (!b.map.legal(edge) || store.arrows(player).getOrDefault(arrow,0) < 1)
                throw new IllegalArgumentException("badEdge");
            store.add(player,arrow,-1);
            store.place(b.id,edge);
            Method result = b.secrets.get(edge.to());
            boolean complete = false;
            if (result != null) {
                long now = tx.at().tick();
                long expires = Math.addExact(now, Math.multiplyExact(3, tx.calendar().dayLength()));
                store.discover(new Discovery(result,b.id,edge.to(),player,now,expires,0,b.map.path(edge)));
                complete = store.discoveries().size() == 3;
                if (complete) auction.cancel(tx);
            }
            store.revise(b.id,tx.sequence(),complete);
            tx.recordIntent("p17/place/" + tx.sequence(), player + "/" + version + "/" + edge + "/" + result);
            return result == null ? "OK" : result.name();
        },version,from,arrow,direction);
    }

    public String remove(Execution tx, UUID player, long version, long edge, boolean confirmed, UUID request) {
        return ActorService.playerRequest(player,request).apply(tx,"p17/remove",() -> {
            Board b = current(version);
            if (!confirmed || !b.map.removable(player,edge)) throw new IllegalArgumentException("disconnect");
            store.remove(b.id,edge,tx.sequence());
            store.revise(b.id,tx.sequence(),false);
            tx.recordIntent("p17/remove/" + tx.sequence(), player + "/" + version + "/" + edge);
            return "OK";
        },version,edge,confirmed);
    }

    static boolean permits(PrototypeRepository store, Company f, Method method, long now) {
        return method == Method.STANDARD || !f.local() && f.sector == Scenario.Sector.BAKERY &&
                store.discoveries().stream().anyMatch(d -> d.method == method && d.permits(f.number,now));
    }

    public String recipe(Execution tx, UUID player, int number, Method method, boolean assign, UUID request) {
        return ActorService.playerRequest(player,request).apply(tx,"p17/recipe",() -> {
            Company f = store.company(number);
            if (f.local() || f.sector != Scenario.Sector.BAKERY) throw new IllegalArgumentException("bakeryOnly");
            actors.authorize(player,f.actor,ActorService.Permission.MANAGE_PRODUCTION);
            long now = tx.at().tick();
            if (assign) {
                if (store.discoveries().stream().noneMatch(d -> d.method == method && d.firm == 0 &&
                        d.player.equals(player) && now < d.expires)) throw new IllegalArgumentException("lockedMethod");
                store.assign(method,number);
            } else {
                if (!permits(store,f,method,now)) throw new IllegalArgumentException("lockedMethod");
                f.method = method;
                store.save(f);
            }
            tx.recordIntent("p17/recipe/" + tx.sequence(), player + "/" + number + "/" + method + "/" + assign);
            return "OK";
        },number,method,assign);
    }
}

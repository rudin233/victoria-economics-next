package com.bbmurloc.victoriaeconomics.persistence.sqlite;

import com.bbmurloc.victoriaeconomics.prototype.*;
import com.bbmurloc.victoriaeconomics.prototype.ArrowAuction.*;
import com.bbmurloc.victoriaeconomics.prototype.HexBoard.*;
import com.bbmurloc.victoriaeconomics.prototype.Negotiations.*;
import com.bbmurloc.victoriaeconomics.prototype.Research.*;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.*;
import java.util.stream.Collectors;

abstract class SqliteMultiplayer extends SqliteGovernance implements OreTrade.Port, Negotiations.Port, Research.Port, ArrowAuction.Port {
    private static final String QUOTES = """
            SELECT q.*,s.actor sa,s.player sp,b.actor ba,b.player bp FROM p17_quote q
            JOIN m1_actor_grant s ON q.sg=s.id JOIN m1_actor_grant b ON q.bg=b.id
            """;

    private static UUID uuid(ResultSet r, String name) throws SQLException {
        return UUID.fromString(r.getString(name));
    }

    private static Quote read(ResultSet r) throws SQLException {
        return new Quote(r.getLong("id"),
                new Party(r.getInt("seller"),uuid(r,"sa"),uuid(r,"sp"),uuid(r,"sg")),
                new Party(r.getInt("buyer"),uuid(r,"ba"),uuid(r,"bp"),uuid(r,"bg")),
                r.getString("good"), r.getLong("units"),r.getLong("price"),uuid(r,"proposer"),
                r.getInt("version"),State.valueOf(r.getString("state")),r.getBoolean("sold"),r.getBoolean("bought"),
                r.getString("settlement") == null ? null : uuid(r,"settlement"));
    }

    @Override public Optional<Quote> quote(long id) {
        return db().query(QUOTES + "WHERE q.id=?",SqliteMultiplayer::read,id).stream().findFirst();
    }

    @Override public List<Quote> quotes(UUID player, long before) {
        return db().query(QUOTES + """
                WHERE q.id<? AND ((s.player=? AND s.revoked_sequence IS NULL) OR
                (b.player=? AND b.revoked_sequence IS NULL)) ORDER BY q.id DESC LIMIT 16
                """,SqliteMultiplayer::read,before,player.toString(),player.toString());
    }

    @Override public void save(Quote q) {
        db().update("""
                INSERT INTO p17_quote VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                ON CONFLICT(id) DO UPDATE SET units=excluded.units,price=excluded.price,total=excluded.total,
                proposer=excluded.proposer,version=excluded.version,state=excluded.state,sold=excluded.sold,
                bought=excluded.bought,settlement=excluded.settlement
                """,q.id(),q.seller().number(),q.buyer().number(),q.seller().grant().toString(),q.buyer().grant().toString(),
                q.good(),q.units(),q.price(),q.total(),q.proposer().toString(),q.version(),q.state().name(),
                q.sold()?1:0,q.bought()?1:0,q.settlement()==null?null:q.settlement().toString());
    }

    @Override public boolean boardComplete() {
        return db().query("SELECT complete FROM p17_board ORDER BY id DESC LIMIT 1",r -> r.getBoolean(1)).getFirst();
    }

    @Override public Board board() {
        var header = db().query("SELECT id,version,complete FROM p17_board ORDER BY id DESC LIMIT 1",
                r -> new long[]{r.getLong(1),r.getLong(2),r.getLong(3)}).getFirst();
        long id = header[0];
        var tiles = new HashMap<Cell,Tile>();
        var secrets = new HashMap<Cell,Method>();
        var closed = new HashSet<Cell>();
        db().query("""
                SELECT c.cell,c.tile,c.secret,d.method FROM p17_cell c LEFT JOIN p17_discovery d
                ON c.board=d.board AND c.cell=d.cell WHERE c.board=?
                """, r -> {
            Cell cell = Cell.decode(r.getInt(1));
            tiles.put(cell,Tile.valueOf(r.getString(2)));
            if (r.getString(3) != null) secrets.put(cell,Method.valueOf(r.getString(3)));
            if (r.getString(4) != null) closed.add(cell);
            return cell;
        },id);
        var edges = db().query("SELECT * FROM p17_edge WHERE board=? AND removed IS NULL ORDER BY id",
                r -> new Edge(r.getLong("id"),uuid(r,"player"),Cell.decode(r.getInt("origin")),
                        Arrow.valueOf(r.getString("arrow")),r.getInt("direction")),id);
        return new Board(id,new HexBoard(header[1],tiles,edges,closed),Map.copyOf(secrets),header[2] != 0);
    }

    @Override public void create(Board board, long seed) {
        db().update("INSERT INTO p17_board VALUES (?,?,?,0)",board.id(),seed,board.map().version());
        board.map().tiles().forEach((c,t) -> db().update("INSERT INTO p17_cell VALUES (?,?,?,?)",
                board.id(),c.code(),t.name(),t==Tile.GOAL?board.secrets().get(c).name():null));
    }

    @Override public void revise(long board, long version, boolean complete) {
        db().update("UPDATE p17_board SET version=?, complete=? WHERE id=?",version,complete?1:0,board);
    }

    @Override public void place(long board, Edge edge) {
        db().update("INSERT INTO p17_edge VALUES (?,?,?,?,?,?,NULL)",edge.id(),board,edge.player().toString(),
                edge.from().code(),edge.arrow().name(),edge.direction());
    }

    @Override public void remove(long board, long edge, long version) {
        if (db().update("UPDATE p17_edge SET removed=? WHERE board=? AND id=? AND removed IS NULL",
                version,board,edge) != 1) throw new IllegalStateException("Missing edge");
    }

    @Override public List<Discovery> discoveries() {
        return db().query("SELECT * FROM p17_discovery",r -> new Discovery(Method.valueOf(r.getString(1)),
                r.getLong(2),Cell.decode(r.getInt(3)),uuid(r,"player"),r.getLong(5),r.getLong(6),r.getInt(7),
                Arrays.stream(r.getString(8).split(",")).map(Long::valueOf).toList()));
    }

    @Override public void discover(Discovery d) {
        db().update("INSERT INTO p17_discovery VALUES (?,?,?,?,?,?,NULL,?)",d.method().name(),d.board(),
                d.goal().code(),d.player().toString(),d.tick(),d.expires(),
                d.path().stream().map(Object::toString).collect(Collectors.joining(",")));
    }

    @Override public void assign(Method method, int number) {
        if (db().update("UPDATE p17_discovery SET firm=? WHERE method=? AND firm IS NULL",number,method.name()) != 1)
            throw new IllegalStateException("Already assigned");
    }

    @Override public Optional<Sale> auction() {
        return db().query("SELECT * FROM p17_sale WHERE state='LIVE' ORDER BY id DESC LIMIT 1",
                r -> new Sale(r.getLong(1),r.getInt(2),r.getLong(3),
                        Arrays.stream(r.getString(4).split(",")).map(Arrow::valueOf).toList(),r.getInt(5)))
                .stream().findFirst();
    }

    @Override public void save(Sale s) {
        db().update("""
                INSERT INTO p17_sale VALUES (?,?,?,?,?,'LIVE')
                ON CONFLICT(id) DO UPDATE SET round=excluded.round,due=excluded.due
                """,s.id(),s.round(),s.due(),s.bag().stream().map(Enum::name).collect(Collectors.joining(",")),s.offset());
    }

    @Override public void finishSale(long id, boolean cancelled) {
        if (db().update("UPDATE p17_sale SET state=? WHERE id=? AND state='LIVE'",
                cancelled?"CANCELLED":"DONE",id) != 1) throw new IllegalStateException("Closed sale");
    }

    @Override public List<Bid> bids(long sale) {
        return db().query("SELECT * FROM p17_bid WHERE sale=?",
                r -> new Bid(r.getInt(2),uuid(r,"player"),uuid(r,"actor"),r.getLong(5),uuid(r,"hold"),r.getLong(7)),sale);
    }

    @Override public void replaceBid(long sale, Bid b) {
        db().update("DELETE FROM p17_bid WHERE sale=? AND lot=? AND player=?",sale,b.lot(),b.player().toString());
        if (b.amount()>0) db().update("INSERT INTO p17_bid VALUES (?,?,?,?,?,?,?)",sale,b.lot(),b.player().toString(),
                b.actor().toString(),b.amount(),b.hold().toString(),b.sequence());
    }

    @Override public void reveal(Reveal r) {
        db().update("INSERT INTO p17_reveal VALUES (?,?,?,?,?,?)",r.sale(),r.round(),r.lot(),r.player().toString(),r.amount(),r.paid());
    }

    @Override public List<Reveal> published() {
        return db().query("""
                SELECT * FROM p17_reveal WHERE sale IN (SELECT id FROM p17_sale ORDER BY id DESC LIMIT 2)
                ORDER BY sale DESC,round DESC,lot,amount DESC
                """, r -> new Reveal(r.getLong(1),r.getInt(2),r.getInt(3),uuid(r,"player"),r.getLong(5),r.getLong(6)));
    }

    @Override public void add(UUID player, Arrow arrow, int change) {
        if (change == 1) db().update("""
                INSERT INTO p17_arrow VALUES (?,?,1) ON CONFLICT(player,arrow) DO UPDATE SET count=count+1
                """,player.toString(),arrow.name());
        else if (change != -1 || db().update("UPDATE p17_arrow SET count=count-1 WHERE player=? AND arrow=? AND count>0",
                player.toString(),arrow.name()) != 1) throw new IllegalStateException("Arrow unavailable");
    }

    @Override public Map<Arrow,Integer> arrows(UUID player) {
        var result = new EnumMap<Arrow,Integer>(Arrow.class);
        db().query("SELECT arrow,count FROM p17_arrow WHERE player=?",r -> {
            Arrow arrow = Arrow.valueOf(r.getString(1));
            result.put(arrow,r.getInt(2));
            return arrow;
        },player.toString());
        return Map.copyOf(result);
    }

    private static OreTrade.Deal oreRow(ResultSet r) throws SQLException {
        return new OreTrade.Deal(r.getLong(1),uuid(r,"seller"),uuid(r,"owner"),r.getInt(4),uuid(r,"manager"),
                uuid(r,"mandate"),r.getString(7),r.getInt(8),r.getLong(9),uuid(r,"proposer"),r.getInt(11),
                OreTrade.State.valueOf(r.getString(12)),r.getString(13)==null?null:uuid(r,"operation"),r.getInt(14),r.getInt(15));
    }
    @Override public OreTrade.Deal ore(long id) {
        return db().query("SELECT * FROM p18_ore WHERE id=?",SqliteMultiplayer::oreRow,id).stream()
                .findFirst().orElseThrow(()->new IllegalArgumentException("staleQuote"));
    }
    @Override public List<OreTrade.Deal> ores(UUID player) {
        return db().query("""
                SELECT * FROM p18_ore WHERE seller=? OR (manager=? AND mandate IN
                (SELECT id FROM m1_actor_grant WHERE revoked_sequence IS NULL))
                ORDER BY (state IN ('DONE','CLOSED')),id DESC LIMIT 32
                """,SqliteMultiplayer::oreRow,player.toString(),player.toString());
    }
    @Override public void save(OreTrade.Deal d) {
        db().update("""
                INSERT INTO p18_ore VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                ON CONFLICT(id) DO UPDATE SET units=excluded.units,price=excluded.price,proposer=excluded.proposer,
                version=excluded.version,state=excluded.state,operation=excluded.operation,slot=excluded.slot,original=excluded.original
                """,d.id(),d.seller().toString(),d.owner().toString(),d.firm(),d.manager().toString(),d.mandate().toString(),
                d.good(),d.units(),d.price(),d.proposer().toString(),d.version(),d.state().name(),
                d.operation()==null?null:d.operation().toString(),d.slot(),d.original());
    }
    private static final String LOCKED = " FROM p18_ore WHERE state IN ('PREPARED','REVIEW') AND ";
    @Override public long inbound(int firm,String good) {
        return db().query("SELECT coalesce(sum(units),0)"+LOCKED+"firm=? AND good=?",r->r.getLong(1),firm,good).getFirst();
    }
    @Override public boolean oreLocked(int firm) {
        return !db().query("SELECT id"+LOCKED+"firm=?",r->r.getLong(1),firm).isEmpty();
    }
    @Override public boolean blocked(UUID player) {
        return !db().query("SELECT id"+LOCKED+"seller=?",r->r.getLong(1),player.toString()).isEmpty();
    }
}

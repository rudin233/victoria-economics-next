package com.bbmurloc.victoriaeconomics.persistence.sqlite;

import com.bbmurloc.victoriaeconomics.inventory.Inventory.Key;
import com.bbmurloc.victoriaeconomics.item.ItemTransfers.*;
import com.bbmurloc.victoriaeconomics.time.EconomicScheduler.Execution;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public final class SqliteItemTransfers implements Repository {
    public record AuditView(Operation operation, long tick, long sequence) {}

    private static final String LATEST_AUDIT = """
            SELECT op.*, audit.at_tick, audit.sequence
            FROM m1_item_operation op JOIN m1_item_audit audit
              ON audit.id=(SELECT max(id) FROM m1_item_audit WHERE operation=op.id)
            """;

    private final SqliteDatabase database;
    public SqliteItemTransfers(SqliteDatabase database) { this.database=database; }
    @Override public Optional<Operation> find(UUID id) {
        return db().query("SELECT * FROM m1_item_operation WHERE id=?", SqliteItemTransfers::operation,
                id.toString()).stream().findFirst();
    }
    @Override public boolean inFlight(UUID player) {
        return !db().query("SELECT id FROM m1_item_operation WHERE player=? AND state<>'CLOSED'",
                row -> row.getString(1),player.toString()).isEmpty();
    }
    @Override public void create(Execution tx, Operation op) {
        var p=op.plan();
        db().update("INSERT INTO m1_item_operation VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,NULL,?)",
                op.id().toString(),p.ledger().toString(),p.player().toString(),p.key().owner().toString(),
                p.key().location().toString(),p.key().good(),p.direction().name(),p.slot(),p.quantity(),p.before(),p.after(),
                p.catalog(),p.hash(),op.state().name(),op.version());
        audit(tx,op);
    }
    @Override public void transition(Execution tx, Operation before, Operation after) {
        if (db().update("UPDATE m1_item_operation SET state=?,outcome=?,version=? WHERE id=? AND state=?",
                after.state().name(),after.outcome()==null?null:after.outcome().name(),after.version(),
                after.id().toString(),before.state().name()) != 1) throw new IllegalStateException("Conversion state changed");
        audit(tx,after);
    }
    private void audit(Execution tx,Operation op) {
        db().update("INSERT INTO m1_item_audit(operation,state,at_tick,sequence,version) VALUES (?,?,?,?,?)",
                op.id().toString(),op.state().name(),tx.at().tick(),tx.sequence(),op.version());
    }

    public List<AuditView> pending() {
        return database.read(snapshot -> snapshot.query(LATEST_AUDIT
                + " WHERE op.state<>'CLOSED' ORDER BY audit.id DESC LIMIT 25", SqliteItemTransfers::auditView));
    }

    public Optional<AuditView> inspect(UUID id) {
        return database.read(snapshot -> snapshot.query(LATEST_AUDIT + " WHERE op.id=?",
                SqliteItemTransfers::auditView, id.toString()).stream().findFirst());
    }

    private static AuditView auditView(ResultSet row) throws SQLException {
        return new AuditView(operation(row), row.getLong("at_tick"), row.getLong("sequence"));
    }
    private static Operation operation(ResultSet row) throws SQLException {
        String outcome=row.getString("outcome");
        var key=new Key(uuid(row,"owner"),uuid(row,"depot"),row.getString("good"));
        var plan=new Plan(uuid(row,"ledger"),uuid(row,"player"),key,Direction.valueOf(row.getString("direction")),
                row.getInt("slot"),row.getInt("quantity"),row.getString("before"),row.getString("after"),
                row.getString("catalog"),row.getString("plan_hash"));
        return new Operation(uuid(row,"id"),plan,State.valueOf(row.getString("state")),
                outcome == null ? null : State.valueOf(outcome),row.getString("version"));
    }
    private static UUID uuid(ResultSet row,String col) throws SQLException { return UUID.fromString(row.getString(col)); }
    private SqliteUnitOfWork db() { return database.currentWrite(); }
}

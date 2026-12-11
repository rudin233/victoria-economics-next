package com.bbmurloc.victoriaeconomics.persistence.sqlite;

import com.bbmurloc.victoriaeconomics.inventory.Inventory;
import com.bbmurloc.victoriaeconomics.inventory.Inventory.*;
import com.bbmurloc.victoriaeconomics.time.EconomicScheduler.Execution;
import java.util.Optional;
import java.util.UUID;

public final class SqliteInventory implements Repository {
    private final SqliteDatabase database;
    public SqliteInventory(SqliteDatabase database) { this.database = database; }

    @Override public Optional<Depot> depot() {
        return db().query("SELECT id,custodian FROM m1_depot WHERE code=?",
                row -> new Depot(UUID.fromString(row.getString(1)), UUID.fromString(row.getString(2))), Inventory.DEPOT)
                .stream().findFirst();
    }
    @Override public void depot(Depot depot) {
        db().update("INSERT INTO m1_depot VALUES (?,?,?)", depot.id().toString(), Inventory.DEPOT, depot.custodian().toString());
    }
    @Override public Position position(Key key) {
        return db().query("SELECT total,reserved FROM m1_stock WHERE owner=? AND depot=? AND good=?",
                r -> new Position(key,r.getLong(1),r.getLong(2)), key.owner().toString(), key.location().toString(), key.good())
                .stream().findFirst().orElse(new Position(key,0,0));
    }
    @Override public void change(Execution tx, Position before, Position after, String kind, UUID operation) {
        Key key = after.key();
        db().update("""
                INSERT INTO m1_stock VALUES (?,?,?,?,?)
                ON CONFLICT(owner,depot,good) DO UPDATE SET total=excluded.total,reserved=excluded.reserved
                """, key.owner().toString(), key.location().toString(), key.good(), after.total(), after.reserved());
        db().update("""
                INSERT INTO m1_stock_movement(owner,depot,good,kind,operation,at_tick,sequence,previous_total,total,previous_reserved,reserved)
                VALUES (?,?,?,?,?,?,?,?,?,?,?)
                """, key.owner().toString(), key.location().toString(), key.good(), kind, operation.toString(),
                tx.at().tick(), tx.sequence(), before.total(), after.total(), before.reserved(), after.reserved());
    }
    @Override public Optional<Hold> hold(UUID operation, Purpose purpose) {
        return db().query("SELECT owner,depot,good,original,remaining FROM m1_stock_hold WHERE operation=? AND purpose=?",
                r -> new Hold(operation,purpose,new Key(UUID.fromString(r.getString(1)), UUID.fromString(r.getString(2)),
                        r.getString(3)),r.getLong(4),r.getLong(5)), operation.toString(), purpose.name()).stream().findFirst();
    }
    @Override public void hold(Hold hold) {
        var key = hold.source();
        db().update("INSERT INTO m1_stock_hold VALUES (?,?,?,?,?,?,?)", hold.operation().toString(),hold.purpose().name(),
                key.owner().toString(),key.location().toString(),key.good(),hold.original(),hold.remaining());
    }
    @Override public void remaining(Hold hold,long remaining) {
        db().update("UPDATE m1_stock_hold SET remaining=? WHERE operation=? AND purpose=?",
                remaining,hold.operation().toString(),hold.purpose().name());
    }
    @Override public long total(String good) {
        return db().query("SELECT coalesce(sum(total),0) FROM m1_stock WHERE good=?", r -> r.getLong(1), good).getFirst();
    }
    @Override public long claimed(String good, Key target) {
        if (target == null) {
            return db().query("SELECT coalesce(sum(quantity),0) FROM m1_inbound_claim WHERE good=?",
                    r -> r.getLong(1), good).getFirst();
        }
        return db().query("SELECT coalesce(sum(quantity),0) FROM m1_inbound_claim WHERE good=? AND owner=? AND depot=?",
                r -> r.getLong(1), good, target.owner().toString(), target.location().toString()).getFirst();
    }
    @Override public Optional<Claim> claim(UUID operation) {
        return db().query("SELECT owner,depot,good,quantity FROM m1_inbound_claim WHERE operation=?",
                r -> new Claim(operation, new Key(UUID.fromString(r.getString(1)), UUID.fromString(r.getString(2)),
                    r.getString(3)), r.getLong(4)), operation.toString()).stream().findFirst();
    }
    @Override public void claim(Claim claim) {
        var key = claim.target();
        db().update("INSERT INTO m1_inbound_claim VALUES (?,?,?,?,?)", claim.operation().toString(),
                key.owner().toString(), key.location().toString(), key.good(), claim.quantity());
    }
    @Override public void removeClaim(UUID operation) {
        db().update("DELETE FROM m1_inbound_claim WHERE operation=?", operation.toString());
    }
    @Override public boolean reconciled() {
        return db().query("""
                SELECT s.good FROM m1_stock s WHERE s.reserved<>(SELECT coalesce(sum(h.remaining),0) FROM m1_stock_hold h
                    WHERE h.owner=s.owner AND h.depot=s.depot AND h.good=s.good)
                    OR s.total<>(SELECT coalesce(sum(m.total-m.previous_total),0) FROM m1_stock_movement m
                        WHERE m.owner=s.owner AND m.depot=s.depot AND m.good=s.good)
                """, r -> r.getString(1)).isEmpty();
    }
    private SqliteUnitOfWork db() { return database.currentWrite(); }
}

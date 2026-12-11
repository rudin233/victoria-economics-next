package com.bbmurloc.victoriaeconomics.persistence.sqlite;

import com.bbmurloc.victoriaeconomics.accounting.Money;
import com.bbmurloc.victoriaeconomics.settlement.Settlement.*;
import com.bbmurloc.victoriaeconomics.time.EconomicScheduler.Execution;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public final class SqliteSettlement implements Repository {
    private final SqliteDatabase database;
    public SqliteSettlement(SqliteDatabase database) { this.database = database; }
    @Override public Optional<Offer> find(UUID id) {
        return db().query("SELECT * FROM m1_trade_offer WHERE id=?", SqliteSettlement::offer, id.toString()).stream().findFirst();
    }
    @Override public List<OfferPageRow> list(UUID actor, int limit, long afterCursor) {
        return db().query("""
                SELECT rowid AS cursor,* FROM m1_trade_offer WHERE (seller=? OR buyer=?) AND rowid>?
                ORDER BY rowid LIMIT ?
                """, row -> new OfferPageRow(row.getLong("cursor"), offer(row)),
                actor.toString(), actor.toString(), afterCursor, limit);
    }
    @Override public void add(Execution tx, Offer offer) {
        db().update("INSERT INTO m1_trade_offer VALUES (?,?,?,?,?,?,?,?,?,?,?,NULL,NULL,NULL)",
                offer.id().toString(), offer.seller().toString(), offer.sellerExecutor().toString(), offer.buyer().toString(),
                offer.depot().toString(), offer.good(), offer.quantity(), offer.price().minor(), offer.status().name(),
                tx.at().tick(), tx.sequence());
    }
    @Override public void transition(Execution tx, Offer offer, Status next, String executor) {
        if (db().update("""
                UPDATE m1_trade_offer SET status=?,closed_at=?,closed_sequence=?,closed_by=? WHERE id=? AND status='OPEN'
                """, next.name(), tx.at().tick(), tx.sequence(), executor, offer.id().toString()) != 1) {
            throw new IllegalStateException("Trade offer changed during transition");
        }
    }
    @Override public void record(Execution tx, Offer offer, UUID buyerExecutor, UUID settlement) {
        db().update("INSERT INTO m1_settlement VALUES (?,?,?,?,?)", settlement.toString(), offer.id().toString(),
                buyerExecutor.toString(), tx.at().tick(), tx.sequence());
    }
    @Override public UUID settledId(UUID offer) {
        return db().query("SELECT id FROM m1_settlement WHERE offer=?", row -> UUID.fromString(row.getString(1)),
                offer.toString()).getFirst();
    }
    private static Offer offer(ResultSet row) throws SQLException {
        return new Offer(uuid(row,"id"),uuid(row,"seller"),uuid(row,"seller_executor"),uuid(row,"buyer"),uuid(row,"depot"),
                row.getString("good"),row.getLong("quantity"),new Money(row.getLong("price")),Status.valueOf(row.getString("status")));
    }
    private static UUID uuid(ResultSet row,String name) throws SQLException { return UUID.fromString(row.getString(name)); }
    private SqliteUnitOfWork db() { return database.currentWrite(); }
}

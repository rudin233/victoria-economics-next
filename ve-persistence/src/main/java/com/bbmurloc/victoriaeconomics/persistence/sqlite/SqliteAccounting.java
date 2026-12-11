package com.bbmurloc.victoriaeconomics.persistence.sqlite;

import com.bbmurloc.victoriaeconomics.accounting.Accounting.*;
import com.bbmurloc.victoriaeconomics.time.EconomicScheduler.Execution;
import java.util.Optional;
import java.util.UUID;

public final class SqliteAccounting implements Repository {
    private final SqliteDatabase database;
    public SqliteAccounting(SqliteDatabase database) { this.database = database; }

    @Override public Optional<Account> find(UUID actor) {
        return db().query("SELECT id,total,reserved FROM m1_account WHERE actor=?",
                r -> new Account(UUID.fromString(r.getString(1)), actor, r.getLong(2), r.getLong(3)), actor.toString()).stream().findFirst();
    }
    @Override public Account create(UUID actor) {
        var account = new Account(UUID.randomUUID(), actor, 0, 0);
        db().update("INSERT INTO m1_account VALUES (?,?,0,0)", account.id().toString(), actor.toString());
        return account;
    }
    @Override public void change(Execution tx, Account before, Account after, String kind, String basis) {
        db().update("UPDATE m1_account SET total=?,reserved=? WHERE id=?", after.total(), after.reserved(), after.id().toString());
        db().update("""
                INSERT INTO m1_money_entry(account,kind,basis,at_tick,sequence,previous_total,total,previous_reserved,reserved)
                VALUES (?,?,?,?,?,?,?,?,?)
                """, after.id().toString(), kind, basis, tx.at().tick(), tx.sequence(),
                before.total(), after.total(), before.reserved(), after.reserved());
    }
    @Override public Optional<Hold> hold(UUID trade) {
        return db().query("SELECT account,original,remaining FROM m1_fund_hold WHERE trade=?",
                r -> new Hold(trade, UUID.fromString(r.getString(1)), r.getLong(2), r.getLong(3)), trade.toString()).stream().findFirst();
    }
    @Override public void hold(Hold hold) {
        db().update("INSERT INTO m1_fund_hold VALUES (?,?,?,?)", hold.trade().toString(), hold.account().toString(),
                hold.original(), hold.remaining());
    }
    @Override public void remaining(UUID trade,long remaining) {
        db().update("UPDATE m1_fund_hold SET remaining=? WHERE trade=?", remaining, trade.toString());
    }
    @Override public Supply supply() {
        return db().query("SELECT total,bootstrap_key FROM m1_money_supply WHERE singleton=1",
                r -> new Supply(r.getLong(1), r.getString(2))).stream().findFirst().orElse(new Supply(0, null));
    }
    @Override public void supply(Supply supply) {
        db().update("""
                INSERT INTO m1_money_supply VALUES (1,?,?)
                ON CONFLICT(singleton) DO UPDATE SET total=excluded.total,bootstrap_key=excluded.bootstrap_key
                """, supply.total(), supply.bootstrapKey());
    }
    @Override public boolean reconciled() {
        long total = db().query("SELECT coalesce(sum(total),0) FROM m1_account", r -> r.getLong(1)).getFirst();
        boolean mismatch = db().query("""
                SELECT a.id FROM m1_account a WHERE a.reserved<>(SELECT coalesce(sum(h.remaining),0)
                    FROM m1_fund_hold h WHERE h.account=a.id)
                    OR a.total<>(SELECT coalesce(sum(m.total-m.previous_total),0) FROM m1_money_entry m WHERE m.account=a.id)
                """, r -> r.getString(1)).size() > 0;
        return total == supply().total() && !mismatch;
    }
    private SqliteUnitOfWork db() { return database.currentWrite(); }
}

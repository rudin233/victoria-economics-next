package com.bbmurloc.victoriaeconomics.persistence.sqlite;

import com.bbmurloc.victoriaeconomics.goods.GoodsCatalog;

public final class SqliteGoods {
    private final SqliteDatabase database;
    public SqliteGoods(SqliteDatabase database) { this.database = database; }

    /** Called inside the startup economic transaction, before exposing any application entry. */
    public void initialize(GoodsCatalog catalog) {
        var db = database.currentWrite();
        var recorded = db.query("SELECT fingerprint FROM m1_catalog WHERE singleton=1", row -> row.getString(1));
        var identities = db.query("SELECT semantic_key FROM m1_good ORDER BY id", row -> row.getString(1));
        var expected = catalog.definitions().stream().map(GoodsCatalog.Good::semanticKey).toList();
        if (recorded.isEmpty() && identities.isEmpty()) {
            db.update("INSERT INTO m1_catalog VALUES (1,?)", catalog.fingerprint());
            for (var good : catalog.definitions()) {
                db.update("INSERT INTO m1_good VALUES (?,?)", good.id(), good.semanticKey());
            }
        } else if (!recorded.equals(java.util.List.of(catalog.fingerprint())) || !identities.equals(expected)) {
            throw new IllegalStateException("Incompatible frozen goods catalog; preserve the existing ledger");
        }
    }
}

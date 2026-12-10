package com.bbmurloc.victoriaeconomics.persistence.sqlite;

import java.nio.file.Path;

/** Test-only asset written on the same connection as facts, effects and completion. */
public final class EconomicTestLedger {
    private EconomicTestLedger() {}

    public static SqliteDatabase open(Path file) {
        return SqliteDatabase.open(file, SqliteSchema.current("/db/schema/fixtures/time_asset.sql"),
                path -> SqliteConnections.open(path, false, false));
    }

    public static void credit(SqliteDatabase db) {
        db.currentWrite().update("INSERT INTO fixture_time_asset VALUES (1)");
    }

    public static int balance(SqliteDatabase db) {
        return db.read(scope -> scope.query("SELECT count(*) FROM fixture_time_asset", rows -> rows.getInt(1))).getFirst();
    }
}

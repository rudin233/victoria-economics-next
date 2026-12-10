package com.bbmurloc.victoriaeconomics.persistence.sqlite;

import java.nio.file.Path;

final class SqliteFixtures {
    static final String OWNER = "/db/schema/fixtures/owner.sql";
    static final String ENTRY = "/db/schema/fixtures/entry.sql";

    private SqliteFixtures() {}

    static SqliteSchema schema() {
        return SqliteSchema.load(OWNER, ENTRY);
    }

    static SqliteDatabase open(Path file) {
        return SqliteDatabase.open(file, schema(), path -> SqliteConnections.open(path, false, false));
    }

    static void insertOwner(SqliteDatabase db, int id, String label) {
        db.currentWrite().update("INSERT INTO fixture_owner VALUES (?, ?)", id, label);
    }
}

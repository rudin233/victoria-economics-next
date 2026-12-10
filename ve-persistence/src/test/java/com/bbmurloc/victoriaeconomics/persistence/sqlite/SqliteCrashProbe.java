package com.bbmurloc.victoriaeconomics.persistence.sqlite;

import java.nio.file.Path;

public final class SqliteCrashProbe {
    private SqliteCrashProbe() {}

    public static void main(String[] args) throws Exception {
        var database = SqliteFixtures.open(Path.of(args[0]));
        boolean commitFirst = Boolean.parseBoolean(args[1]);
        database.submit(() -> database.inTransaction(() -> {
            SqliteFixtures.insertOwner(database, 2, "child");
            if (!commitFirst) {
                Runtime.getRuntime().halt(47);
            }
            return null;
        })).get();
        Runtime.getRuntime().halt(47);
    }
}

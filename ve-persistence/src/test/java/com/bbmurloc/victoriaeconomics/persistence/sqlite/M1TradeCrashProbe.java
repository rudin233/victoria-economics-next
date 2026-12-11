package com.bbmurloc.victoriaeconomics.persistence.sqlite;

import java.nio.file.Path;
import java.util.UUID;

public final class M1TradeCrashProbe {
    private M1TradeCrashProbe() {}

    public static void main(String[] args) throws Exception {
        var db=SqliteDatabase.open(Path.of(args[0]));
        var runtime=M1LedgerTest.runtime(db);
        var service=new M1SettlementTest.Services(db);
        boolean afterCommit=Boolean.parseBoolean(args[5]);
        M1LedgerTest.get(runtime.submit(tx -> {
            service.settlement.accept(tx,UUID.fromString(args[1]),UUID.fromString(args[2]),
                    UUID.fromString(args[3]),UUID.fromString(args[4]));
            if (!afterCommit) Runtime.getRuntime().halt(49);
            return null;
        }));
        Runtime.getRuntime().halt(49);
    }
}

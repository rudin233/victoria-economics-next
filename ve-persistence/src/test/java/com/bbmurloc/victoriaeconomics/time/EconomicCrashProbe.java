package com.bbmurloc.victoriaeconomics.time;

import com.bbmurloc.victoriaeconomics.persistence.sqlite.EconomicTestLedger;
import com.bbmurloc.victoriaeconomics.persistence.sqlite.SqliteDatabase;
import com.bbmurloc.victoriaeconomics.persistence.sqlite.SqliteEconomicTimeStore;
import java.nio.file.Path;
import java.util.Map;

public final class EconomicCrashProbe {
    private EconomicCrashProbe() {}

    public static void main(String[] args) throws Exception {
        String point = args[1];
        var database = EconomicTestLedger.open(Path.of(args[0]));
        var scheduler = new EconomicScheduler(database, new SqliteEconomicTimeStore(database), handlers(database, point));
        database.submit(() -> {
            scheduler.initialize(EconomicCalendar.DEFAULT);
            scheduler.command(context -> {
                context.register(new EconomicSchedule("recover", 1, "fixture", 1, "",
                        new EconomicTime(5), null, 0, 2));
                return null;
            });
            scheduler.accept(new EconomicDuration(9), 123);
            if (!point.equals("target")) {
                scheduler.step(); // Establish B without changing C.
                if (!point.equals("boundary")) {
                    scheduler.step(); // One atomic asset/intent/progress unit.
                    if (point.equals("complete")) {
                        scheduler.step(); // Completion is committed, but B is still open.
                    }
                }
            }
            Runtime.getRuntime().halt(47);
            return null;
        }).get();
    }

    public static Map<String, EconomicScheduler.Handler> handlers(SqliteDatabase database, String point) {
        return Map.of("fixture", new EconomicScheduler.Handler(1, (context, occurrence) -> {
            String key = "fixture/" + occurrence.cursor();
            context.once(key, () -> {
                EconomicTestLedger.credit(database);
                context.recordIntent(key, "test-only effect");
                return "receipt";
            });
            if (point.equals("rollback")) {
                Runtime.getRuntime().halt(47);
            }
            return occurrence.cursor() == 0 ? EconomicScheduler.Outcome.CONTINUE : EconomicScheduler.Outcome.SUCCEEDED;
        }));
    }
}

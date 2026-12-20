package com.bbmurloc.victoriaeconomics.prototype;

import java.util.*;
import com.bbmurloc.victoriaeconomics.prototype.PrototypeRepository.*;
import static com.bbmurloc.victoriaeconomics.prototype.Scenario.*;

final class Labour {
    private Labour() {}

    static Rates update(PrototypeRepository store, int id, long now, List<Company> firms) {
        Rates old = store.rates(id);
        long day = Operations.day(now);
        if (old.day() >= day) return old;
        long end = day * BALLOT_PERIOD;
        long a = store.sample(id, end - BALLOT_PERIOD, end, false).mean();
        long local = store.sample(id, end - BALLOT_PERIOD, end, true).mean();
        long anchor = local > 0 ? local : old.anchor();
        long base = a == 0 ? (local == 0 ? old.base() : local) : Math.max(anchor,(anchor + a + 1) / 2);
        for (Company f : firms) if (f.local()) {
            var op = store.operations(f.number,day - 1);
            long hours = op.made() / f.output() * f.sector.workers;
            long net = Math.max(0,op.revenue() - f.dayDirect);
            if (hours > 0) f.localRate = net / hours;
            else if (op.sold() > 0) {
                // Delayed sale with no completions: use the sold fraction of identical prior batches.
                f.localRate = net * f.output() / (op.sold() * f.sector.workers);
            }
            f.dayDirect = 0;
        }
        var next = new Rates(day,base,a,local,anchor);
        store.rates(id,next);
        return next;
    }

    static long rate(Company f, Rates r) { return f.local() ? f.localRate : f.wage.rate(r.base()); }

    static List<Company> priority(List<Company> firms, Rates r, long tick) {
        var sorted = new ArrayList<>(firms);
        sorted.sort(Comparator.comparingLong((Company f) -> rate(f,r)).reversed().thenComparing(Company::local));
        for (int i = 0; i < sorted.size();) {
            int end = i + 1;
            while (end < sorted.size() && sorted.get(end).local() == sorted.get(i).local() && rate(sorted.get(end),r) == rate(sorted.get(i),r)) end++;
            Collections.rotate(sorted.subList(i,end), -Math.floorMod(tick / PERIOD, end-i));
            i = end;
        }
        return sorted;
    }
}

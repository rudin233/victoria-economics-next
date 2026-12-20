package com.bbmurloc.victoriaeconomics.prototype;

import java.util.*;
import com.bbmurloc.victoriaeconomics.prototype.PrototypeRepository.*;
import static com.bbmurloc.victoriaeconomics.prototype.Scenario.*;

final class Labour {
    private Labour() {}

    static Rates update(PrototypeRepository store, int id, long now) {
        Rates old = store.rates(id);
        long day = Operations.day(now);
        if (old.day() >= day) return old;
        long end = day * BALLOT_PERIOD;
        long a = store.sample(id, end - BALLOT_PERIOD, end, false).mean();
        long base = a == 0 ? old.base() : (old.anchor() + a + 1) / 2;
        var next = new Rates(day,base,a,0,old.anchor());
        store.rates(id,next);
        return next;
    }

    static long rate(Company f, Rates r) { return f.wage.rate(r.base()); }

    static List<Company> priority(List<Company> firms, Rates r, long tick) {
        var sorted = new ArrayList<>(firms);
        sorted.sort(Comparator.comparingLong((Company f) -> rate(f,r)).reversed());
        for (int i = 0; i < sorted.size();) {
            int end = i + 1;
            while (end < sorted.size() && rate(sorted.get(end),r) == rate(sorted.get(i),r)) end++;
            Collections.rotate(sorted.subList(i,end), -Math.floorMod(tick / PERIOD, end-i));
            i = end;
        }
        return sorted;
    }
}

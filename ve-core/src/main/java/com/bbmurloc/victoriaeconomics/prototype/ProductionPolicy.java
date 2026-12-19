package com.bbmurloc.victoriaeconomics.prototype;

import com.bbmurloc.victoriaeconomics.prototype.PrototypeRepository.Company;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import static com.bbmurloc.victoriaeconomics.prototype.Scenario.*;

/** Targets are per company. Only idle lines can start, so all prior WIP has settled at this point. */
public record ProductionPolicy(Mode mode, int lines, int target, int reserve, long cash, boolean imports) {
    public enum Mode { FULL, CAPPED, TARGET }
    public enum Setting { FULL, CAPPED, TARGET, BUFFER, FLOOR, LOCAL, IMPORT }
    public static final ProductionPolicy DEFAULT = new ProductionPolicy(Mode.FULL, MACHINES, 0, 0, 0, false);

    public ProductionPolicy change(Setting setting, long value, Sector sector) {
        if (value < 0 || value > supply()) throw new IllegalArgumentException("Plan range");
        int n = (int) value;
        return switch (setting) {
            case FULL -> new ProductionPolicy(Mode.FULL, MACHINES, target, reserve, cash, imports);
            case CAPPED -> {
                if (n < 1 || n > MACHINES) throw new IllegalArgumentException("Plan range");
                yield new ProductionPolicy(Mode.CAPPED, n, target, reserve, cash, imports);
            }
            case TARGET -> {
                if (n > sector.capacity) throw new IllegalArgumentException("Plan range");
                yield new ProductionPolicy(Mode.TARGET, lines, n, reserve, cash, imports);
            }
            case BUFFER -> {
                if (sector.input == 0 || n > Sector.FARM.capacity) throw new IllegalArgumentException("Plan range");
                yield new ProductionPolicy(mode, lines, target, n, cash, imports);
            }
            case FLOOR -> new ProductionPolicy(mode, lines, target, reserve, value, imports);
            case LOCAL, IMPORT -> new ProductionPolicy(mode, lines, target, reserve, cash, setting == Setting.IMPORT);
        };
    }

    int scale(int ready, int output, long owned) {
        int count = Math.min(lines, ready);
        if (mode != Mode.TARGET) return count;
        return Math.min(count, (int) Math.ceilDiv(Math.max(0L, target - owned), output));
    }

    /** Rotate only within one product and one quote. Input list is in stable company order. */
    static List<Company> offers(List<Company> firms, long tick) {
        var list = new ArrayList<>(firms);
        list.sort(Comparator.comparingLong((Company f) -> f.plan.quote()).thenComparing(f -> f.sector));
        for (int i = 0; i < list.size();) {
            Company first = list.get(i);
            int end = i + 1;
            while (end < list.size() && first.sector == list.get(end).sector
                    && first.plan.quote() == list.get(end).plan.quote()) end++;
            java.util.Collections.rotate(list.subList(i, end), -Math.floorMod(tick / PERIOD, end - i));
            i = end;
        }
        return list;
    }
}

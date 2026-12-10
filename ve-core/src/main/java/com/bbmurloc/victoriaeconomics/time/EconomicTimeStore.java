package com.bbmurloc.victoriaeconomics.time;

import com.bbmurloc.victoriaeconomics.time.EconomicSchedule.Occurrence;
import java.util.Optional;

/** Repository port. All methods run in the current writer transaction. */
public interface EconomicTimeStore {
    EconomicClockState initialize(EconomicCalendar calendar);
    EconomicClockState load();
    void save(EconomicClockState state);
    long nextSequence();

    Optional<Occurrence> firstDue(EconomicTime atOrBefore);
    long latestRevision(String id);
    void register(Occurrence occurrence, long sequence);
    boolean cancel(String id, long revision);
    void progress(Occurrence current, long cursor);
    void finish(Occurrence current, long executionSequence, EconomicScheduler.Outcome outcome, Long nextIndex);
    Optional<String> effect(String key);
    void recordEffect(String key, String result);
    void recordIntent(String key, String payload, EconomicTime at, long sequence);
}

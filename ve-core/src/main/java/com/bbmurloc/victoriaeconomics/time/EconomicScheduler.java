package com.bbmurloc.victoriaeconomics.time;

import com.bbmurloc.victoriaeconomics.time.EconomicSchedule.Occurrence;
import com.bbmurloc.victoriaeconomics.transaction.TransactionRunner;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Supplier;

/** Transactional scheduling algorithm. Called only on the owning writer, by the runtime. */
public final class EconomicScheduler {
    private final TransactionRunner transactions;
    private final EconomicTimeStore store;
    private final Map<String, Handler> handlers;

    public EconomicScheduler(TransactionRunner transactions, EconomicTimeStore store, Map<String, Handler> handlers) {
        this.transactions = Objects.requireNonNull(transactions);
        this.store = Objects.requireNonNull(store);
        this.handlers = Map.copyOf(handlers);
    }

    public EconomicClockState initialize(EconomicCalendar calendar) {
        return transactions.inTransaction(() -> store.initialize(calendar));
    }

    EconomicClockState accept(EconomicDuration ticks, long logicalNanos) {
        if (logicalNanos < 0) {
            throw new IllegalArgumentException("Negative monotonic duration");
        }
        return transactions.inTransaction(() -> save(store.load().accept(ticks, logicalNanos)));
    }

    EconomicClockState pause(boolean paused) {
        return transactions.inTransaction(() -> save(store.load().withPause(paused)));
    }

    /** One short transaction, including at most one handler unit. */
    EconomicClockState step() {
        return transactions.inTransaction(() -> {
            var state = store.load();
            if (state.boundary() == null) {
                var first = store.firstDue(state.target());
                if (first.isEmpty()) {
                    return save(state.at(state.target(), null));
                }
                var due = first.orElseThrow().scheduledAt();
                if (due.compareTo(state.committed()) <= 0) {
                    throw new IllegalStateException("Outstanding work at or before the last stable instant");
                }
                return save(state.at(state.committed(), due));
            }

            var due = store.firstDue(state.boundary());
            if (due.isEmpty()) {
                return save(state.at(state.boundary(), null));
            }
            var occurrence = due.orElseThrow();
            if (!occurrence.scheduledAt().equals(state.boundary())) {
                throw new IllegalStateException("Outstanding work precedes the active boundary");
            }
            var handler = requireHandler(occurrence.schedule());
            long sequence = store.nextSequence();
            var context = new Execution(state.calendar(), state.boundary(), sequence, occurrence.scheduledAt());
            Outcome outcome;
            try {
                outcome = Objects.requireNonNull(handler.work().apply(context, occurrence));
            } finally {
                context.expire();
            }
            if (outcome == Outcome.CONTINUE) {
                long cursor = Math.incrementExact(occurrence.cursor());
                if (cursor >= occurrence.schedule().workSize()) {
                    throw new IllegalStateException("Handler exceeded the durable work range");
                }
                store.progress(occurrence, cursor);
            } else {
                store.finish(occurrence, sequence, outcome, nextIndex(occurrence));
            }
            return state;
        });
    }

    private static Long nextIndex(Occurrence current) {
        if (current.schedule().interval() == null) {
            return null;
        }
        try {
            long index = Math.incrementExact(current.index());
            current.schedule().due(index);
            return index;
        } catch (ArithmeticException exhaustedTimeline) {
            // The completed occurrence remains valid. There is no representable next one.
            return null;
        }
    }

    <T> Receipt<T> command(Function<Execution, T> operation) {
        return transactions.inTransaction(() -> {
            var state = store.load();
            if (state.boundary() != null) {
                throw new IllegalStateException("Ordinary modification during an open boundary");
            }
            var context = new Execution(state.calendar(), state.committed(), store.nextSequence(), null);
            try {
                return new Receipt<>(context.at(), context.sequence(), operation.apply(context));
            } finally {
                context.expire();
            }
        });
    }

    private EconomicClockState save(EconomicClockState state) {
        store.save(state);
        return state;
    }

    private Handler requireHandler(EconomicSchedule schedule) {
        var handler = handlers.get(schedule.handlerType());
        if (handler == null || handler.version() != schedule.payloadVersion()) {
            throw new IllegalStateException("Unknown or incompatible handler " + schedule.handlerType()
                    + " version " + schedule.payloadVersion());
        }
        return handler;
    }

    public enum Outcome { CONTINUE, SUCCEEDED, REJECTED }

    @FunctionalInterface
    public interface Work {
        Outcome apply(Execution execution, Occurrence occurrence);
    }

    public record Handler(int version, Work work) {
        public Handler {
            if (version < 1) { throw new IllegalArgumentException("Invalid handler version"); }
            Objects.requireNonNull(work);
        }
    }

    public record Receipt<T>(EconomicTime executedAt, long executionSequence, T result) {}

    /** Transaction-scoped API. Handlers must not perform external side effects or wait on other threads. */
    public final class Execution {
        private final EconomicCalendar calendar;
        private final EconomicTime at;
        private final long sequence;
        private final EconomicTime scheduledAt;
        private final Thread owner = Thread.currentThread();
        private boolean active = true;

        private Execution(EconomicCalendar calendar, EconomicTime at, long sequence, EconomicTime scheduledAt) {
            this.calendar = calendar;
            this.at = at;
            this.sequence = sequence;
            this.scheduledAt = scheduledAt;
        }

        public EconomicCalendar calendar() { return calendar; }
        public EconomicTime at() { return at; }
        public long sequence() { return sequence; }
        public EconomicTime scheduledAt() { return scheduledAt; }

        public void register(EconomicSchedule schedule) {
            checkActive();
            requireHandler(schedule);
            if (store.latestRevision(schedule.id()) != 0 || schedule.revision() != 1) {
                throw new IllegalArgumentException("Schedule identity already used or invalid first revision");
            }
            insertFuture(schedule);
        }

        public void replace(long expectedRevision, EconomicSchedule replacement) {
            requireStable();
            requireHandler(replacement);
            requireFuture(replacement);
            if (expectedRevision < 1 || expectedRevision != store.latestRevision(replacement.id())
                    || replacement.revision() != Math.incrementExact(expectedRevision)
                    || !store.cancel(replacement.id(), expectedRevision)) {
                throw new IllegalArgumentException("Schedule revision is stale or inactive");
            }
            insertFuture(replacement);
        }

        public boolean cancel(String id, long revision) {
            requireStable();
            EconomicSchedule.requireKey(id);
            return store.cancel(id, revision);
        }

        private void insertFuture(EconomicSchedule schedule) {
            requireFuture(schedule);
            store.register(new Occurrence(schedule, schedule.firstIndex(), 0), store.nextSequence());
        }

        private void requireFuture(EconomicSchedule schedule) {
            if (schedule.due(schedule.firstIndex()).compareTo(at) <= 0) {
                throw new IllegalArgumentException("Schedule must be strictly in the economic future");
            }
        }

        /** A domain-defined stable key, independent of schedule revision. */
        public String once(String key, Supplier<String> effect) {
            checkActive();
            EconomicSchedule.requireKey(key);
            return store.effect(key).orElseGet(() -> {
                String result = Objects.requireNonNull(effect.get());
                store.recordEffect(key, result);
                return result;
            });
        }

        /** Records a subsequent intent in the transaction. External delivery belongs to its domain. */
        public void recordIntent(String key, String payload) {
            checkActive();
            EconomicSchedule.requireKey(key);
            store.recordIntent(key, Objects.requireNonNull(payload), at, sequence);
        }

        private void requireStable() {
            checkActive();
            if (scheduledAt != null) {
                throw new IllegalStateException("Schedule changes require a stable boundary");
            }
        }

        private void checkActive() {
            if (!active || Thread.currentThread() != owner) {
                throw new IllegalStateException("Economic execution is outside its transaction");
            }
        }

        private void expire() { active = false; }
    }
}

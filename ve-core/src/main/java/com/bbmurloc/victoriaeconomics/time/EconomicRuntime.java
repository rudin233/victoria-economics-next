package com.bbmurloc.victoriaeconomics.time;

import com.bbmurloc.victoriaeconomics.time.EconomicScheduler.Execution;
import com.bbmurloc.victoriaeconomics.time.EconomicScheduler.Receipt;
import java.util.ArrayDeque;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/** A bounded FIFO and one coalesced writer wakeup. The signal thread never touches the ledger. */
public final class EconomicRuntime implements AutoCloseable {
    public enum Phase { STARTING, RUNNING, PAUSED, BACKPRESSURE, STOPPING }

    public record Options(int queueCapacity, int stepsPerTurn, int multiplier, long wakeMillis,
                          long highBacklog, long lowBacklog) {
        public static final Options REALTIME = new Options(64, 8, 1, 1_000, Long.MAX_VALUE, Long.MAX_VALUE - 1);

        public Options {
            if (queueCapacity < 1 || stepsPerTurn < 1 || multiplier < 0 || wakeMillis < 1
                    || lowBacklog < 0 || highBacklog <= lowBacklog) {
                throw new IllegalArgumentException("Invalid economic runtime options");
            }
        }
    }

    /**
     * Positions reflect the last committed writer transaction. An open boundary means queries must
     * account for partial progress. This diagnostic is not a database read snapshot.
     */
    public record Snapshot(EconomicClockState clock, Phase phase, int queuedCommands,
                           long lastQueueWaitNanos, long boundaryNanos, String failure) {}

    private static final EconomicDuration ZERO = new EconomicDuration(0);
    private final EconomicScheduler scheduler;
    private final Consumer<Runnable> dispatch;
    private final EconomicCalendar calendar;
    private final Options options;
    private final LongSupplier nanoTime;
    private final ScheduledExecutorService signals = Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().name("ve-economic-clock-signal").daemon(true).factory());
    private final ArrayDeque<Queued<?>> queue = new ArrayDeque<>();
    private final CompletableFuture<Void> ready = new CompletableFuture<>();
    private final CompletableFuture<Void> stopped = new CompletableFuture<>();

    private Phase phase = Phase.STARTING;
    private EconomicClockState clock;
    private Throwable failure;
    private boolean outstanding;
    private boolean externalProtection;
    private boolean backlogProtection;
    private long pendingNanos;
    private long sampledAt;
    private long boundarySince;
    private long lastQueueWait;
    private volatile Thread writerThread;

    /** Dispatch must enqueue to the existing writer and return without waiting for completion. */
    public EconomicRuntime(EconomicScheduler scheduler, Consumer<Runnable> dispatch, EconomicCalendar calendar,
                           Options options, LongSupplier nanoTime) {
        this.scheduler = Objects.requireNonNull(scheduler);
        this.dispatch = Objects.requireNonNull(dispatch);
        this.calendar = Objects.requireNonNull(calendar);
        this.options = Objects.requireNonNull(options);
        this.nanoTime = Objects.requireNonNull(nanoTime);
        synchronized (this) {
            requestPump();
            if (options.multiplier() > 0) {
                signals.scheduleWithFixedDelay(this::sample, options.wakeMillis(), options.wakeMillis(), TimeUnit.MILLISECONDS);
            }
        }
    }

    public CompletableFuture<Void> ready() {
        return ready.thenApplyAsync(value -> value);
    }

    public CompletableFuture<Void> termination() {
        return stopped.thenApplyAsync(value -> value);
    }

    public synchronized Snapshot snapshot() {
        long duration = clock == null || clock.boundary() == null ? 0 : Math.max(0, nanoTime.getAsLong() - boundarySince);
        return new Snapshot(clock, phase, queue.size(), lastQueueWait, duration,
                failure == null ? null : failure.getClass().getSimpleName() + ": " + failure.getMessage());
    }

    public <T> CompletableFuture<Receipt<T>> submit(Function<Execution, T> command) {
        Objects.requireNonNull(command);
        return enqueue(() -> scheduler.command(command));
    }

    /** Explicit time input for an isolated manual driver (multiplier zero). Completes when T is durable. */
    public CompletableFuture<EconomicClockState> advance(EconomicDuration duration) {
        Objects.requireNonNull(duration);
        if (options.multiplier() != 0) {
            throw new IllegalStateException("Manual budget is reserved for the manual driver");
        }
        return enqueue(() -> {
            synchronized (this) {
                if (phase != Phase.RUNNING) {
                    throw new RejectedExecutionException("Economic time budget is paused or protected");
                }
            }
            var state = scheduler.accept(duration, 0);
            updateClock(state);
            return state;
        });
    }

    /** Trusted maintenance input, not exposed as a player command. */
    public CompletableFuture<EconomicClockState> pause(boolean paused) {
        return enqueue(() -> {
            synchronized (this) {
                takeSample();
            }
            persistSample();
            var state = scheduler.pause(paused);
            updateClock(state);
            return state;
        });
    }

    /** An external, trusted overload signal. Recovery resets the monotonic baseline. */
    public synchronized void protect(boolean protectedNow) {
        rejectWriterCall();
        if (phase != Phase.STOPPING && failure == null) {
            takeSample();
            externalProtection = protectedNow;
            refreshPhase();
            requestPump();
        }
    }

    /** Explicit sampling seam for deterministic driving; timer calls the same path. */
    public synchronized void sample() {
        if (phase == Phase.RUNNING && failure == null) {
            try {
                takeSample();
                if (pendingNanos != 0) {
                    requestPump();
                }
            } catch (RuntimeException problem) {
                fail(problem);
            }
        }
    }

    private void takeSample() {
        if (phase == Phase.RUNNING && options.multiplier() > 0) {
            long now = nanoTime.getAsLong();
            long elapsed = now - sampledAt; // nanoTime supports signed wrap via subtraction.
            if (elapsed < 0) {
                throw new IllegalStateException("Monotonic economic time source moved backward");
            }
            pendingNanos = Math.addExact(pendingNanos, Math.multiplyExact(elapsed, options.multiplier()));
            sampledAt = now;
        }
    }

    private synchronized <T> CompletableFuture<T> enqueue(Supplier<T> operation) {
        rejectWriterCall();
        if (!ready.isDone() || failure != null || phase == Phase.STOPPING || queue.size() == options.queueCapacity()) {
            return CompletableFuture.failedFuture(new RejectedExecutionException("Economic commands unavailable or queue full"));
        }
        var pending = new Queued<>(operation, nanoTime.getAsLong(), new CompletableFuture<>());
        queue.addLast(pending);
        requestPump();
        // A caller cancelling a response does not silently cancel already accepted work.
        return pending.result().thenApplyAsync(value -> value);
    }

    private void rejectWriterCall() {
        if (Thread.currentThread() == writerThread) {
            throw new IllegalStateException("Economic writer cannot submit or wait on itself");
        }
    }

    private void requestPump() {
        if (!outstanding && !signals.isShutdown()) {
            outstanding = true;
            signals.execute(this::sendPump);
        }
    }

    private void sendPump() {
        try {
            dispatch.accept(this::pump);
        } catch (RejectedExecutionException busy) {
            synchronized (this) {
                if (!signals.isShutdown()) {
                    signals.schedule(this::sendPump, 10, TimeUnit.MILLISECONDS);
                }
            }
        } catch (RuntimeException | Error problem) {
            fail(problem);
        }
    }

    private void pump() {
        writerThread = Thread.currentThread();
        try {
            if (clock == null && phaseIsNotStopping()) {
                updateClock(scheduler.initialize(calendar));
            }
            persistSample();
            for (int step = 0; step < options.stepsPerTurn(); step++) {
                if (!phaseIsNotStopping()) {
                    break;
                }
                serviceOneCommand();
                if (needsAdvance()) {
                    updateClock(scheduler.step());
                } else {
                    break;
                }
            }
        } catch (RuntimeException | Error problem) {
            fail(problem);
        } finally {
            writerThread = null;
            synchronized (this) {
                outstanding = false;
                if (failure == null && phase == Phase.STOPPING && pendingNanos == 0) {
                    signals.shutdown();
                    stopped.complete(null);
                } else if (failure == null && (needsAdvance() || !queue.isEmpty() || pendingNanos != 0)) {
                    requestPump();
                }
            }
        }
    }

    private synchronized boolean phaseIsNotStopping() {
        return phase != Phase.STOPPING;
    }

    private synchronized boolean needsAdvance() {
        return phase != Phase.STOPPING && clock != null && clock.backlog() > 0;
    }

    private void persistSample() {
        long sample;
        synchronized (this) {
            sample = pendingNanos;
            pendingNanos = 0;
        }
        if (sample != 0) {
            updateClock(scheduler.accept(ZERO, sample));
        }
    }

    private void serviceOneCommand() {
        Queued<?> next;
        synchronized (this) {
            if (!ready.isDone() || phase == Phase.STOPPING || clock.boundary() != null || queue.isEmpty()) {
                return;
            }
            next = queue.removeFirst();
            lastQueueWait = Math.max(0, nanoTime.getAsLong() - next.enqueuedAt());
        }
        next.execute();
    }

    private synchronized void updateClock(EconomicClockState state) {
        if (state.boundary() != null && (clock == null || !state.boundary().equals(clock.boundary()))) {
            boundarySince = nanoTime.getAsLong();
        }
        clock = state;
        if (phase == Phase.STARTING && clock.backlog() == 0) {
            phase = Phase.PAUSED;
            refreshPhase();
            ready.complete(null);
        } else {
            refreshPhase();
        }
    }

    private void refreshPhase() {
        if (phase == Phase.STARTING || phase == Phase.STOPPING) {
            return;
        }
        long backlog = clock.backlog();
        backlogProtection = backlogProtection ? backlog > options.lowBacklog() : backlog >= options.highBacklog();
        Phase next = clock.paused() ? Phase.PAUSED
                : externalProtection || backlogProtection ? Phase.BACKPRESSURE : Phase.RUNNING;
        if (next == Phase.RUNNING && phase != Phase.RUNNING) {
            sampledAt = nanoTime.getAsLong();
        }
        phase = next;
    }

    private synchronized void fail(Throwable problem) {
        failure = problem;
        phase = Phase.STOPPING;
        signals.shutdown();
        ready.completeExceptionally(problem);
        cancelCommands(problem);
        stopped.completeExceptionally(problem);
    }

    private void cancelCommands(Throwable problem) {
        while (!queue.isEmpty()) {
            queue.removeFirst().result().completeExceptionally(problem);
        }
    }

    @Override
    public void close() {
        synchronized (this) {
            rejectWriterCall();
            if (phase != Phase.STOPPING) {
                try {
                    takeSample();
                } catch (RuntimeException problem) {
                    fail(problem);
                }
                phase = Phase.STOPPING;
                var closing = new RejectedExecutionException("Economic runtime is stopping");
                ready.completeExceptionally(closing);
                cancelCommands(closing);
                requestPump();
            }
        }
        try {
            stopped.get(30, TimeUnit.SECONDS);
        } catch (InterruptedException problem) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Economic shutdown interrupted", problem);
        } catch (ExecutionException | TimeoutException problem) {
            throw new IllegalStateException("Economic runtime did not stop cleanly", problem);
        }
    }

    private record Queued<T>(Supplier<T> action, long enqueuedAt, CompletableFuture<T> result) {
        void execute() {
            try {
                result.complete(action.get());
            } catch (RuntimeException problem) {
                result.completeExceptionally(problem);
            } catch (Error problem) {
                result.completeExceptionally(problem);
                throw problem;
            }
        }
    }
}

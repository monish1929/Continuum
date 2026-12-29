package continuum.service;

import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public class RebalanceScheduler implements AutoCloseable {

    private final StorageEngine engine;

    private final long intervalSeconds;

    private final ScheduledExecutorService executor;

    private boolean started = false;

    public RebalanceScheduler(
            StorageEngine engine,
            long intervalSeconds) {

        this.engine = Objects.requireNonNull(engine);

        if (intervalSeconds <= 0) {

            throw new IllegalArgumentException(
                    "Interval must be positive");
        }

        this.intervalSeconds = intervalSeconds;

        this.executor =
                Executors.newSingleThreadScheduledExecutor();
    }

    public synchronized void start() {

        if (started || executor.isShutdown()) {

            throw new IllegalStateException(
                    "Scheduler already started or stopped");
        }

        started = true;

        executor.scheduleWithFixedDelay(
                this::runRebalance,
                0,
                intervalSeconds,
                TimeUnit.SECONDS
        );

        System.out.println(
                "Rebalance scheduler started");
    }

    private void runRebalance() {

        try {

            System.out.println(
                    "\nRunning background capacity check...");

            boolean moved = engine.rebalanceOnce();

            if (moved) {

                System.out.println(
                        "Automatic rebalancing successful");
            }

        } catch (Exception e) {

            System.err.println(
                    "Automatic rebalancing failed: " + e);
        }
    }

    @Override
    public synchronized void close() {

        executor.shutdown();

        try {

            if (!executor.awaitTermination(
                    30, TimeUnit.SECONDS)) {

                executor.shutdownNow();

                if (!executor.awaitTermination(
                        10, TimeUnit.SECONDS)) {

                    throw new IllegalStateException(
                            "Scheduler did not terminate");
                }
            }

        } catch (InterruptedException e) {

            executor.shutdownNow();

            Thread.currentThread().interrupt();

            throw new IllegalStateException(
                    "Scheduler shutdown interrupted", e);
        }

        System.out.println(
                "Rebalance scheduler stopped");
    }
}

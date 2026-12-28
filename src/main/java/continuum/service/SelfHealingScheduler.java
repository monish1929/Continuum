package continuum.service;

import continuum.model.FileMetaData;
import continuum.model.StorageHealthStatus;

import java.util.List;
import java.util.Objects;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

public class SelfHealingScheduler implements AutoCloseable {

    private final StorageEngine engine;

    private final ScheduledExecutorService scheduler;

    private ScheduledFuture<?> task;

    private final long intervalSeconds;

    public SelfHealingScheduler(
            StorageEngine engine,
            long intervalSeconds) {

        if (intervalSeconds <= 0) {

            throw new IllegalArgumentException(
                    "Interval must be positive");
        }

        this.engine = Objects.requireNonNull(engine);

        this.intervalSeconds = intervalSeconds;

        this.scheduler =
                Executors.newSingleThreadScheduledExecutor();
    }

    // Start background monitoring
    public synchronized void start() {

        if (scheduler.isShutdown()) {

            throw new IllegalStateException(
                    "Scheduler is closed");
        }

        if (task != null && !task.isDone()) {
            return;
        }

        task = scheduler.scheduleWithFixedDelay(
                this::runHealthCheck,
                0,
                intervalSeconds,
                TimeUnit.SECONDS
        );

        System.out.println(
                "Self-healing scheduler started");
    }

    // Periodically inspect stored files
    private void runHealthCheck() {

        try {

            System.out.println(
                    "\nRunning background health check...");

            List<FileMetaData> files =
                    engine.listFiles();

            for (FileMetaData metadata : files) {

                if (Thread.currentThread().isInterrupted()) {
                    return;
                }

                String fileId = metadata.getFileId();

                try {

                    // Skip previous storage versions
                    if (!engine.isEncryptedFile(fileId)) {
                        continue;
                    }

                    StorageHealthStatus health =
                            engine.inspectFileHealth(fileId);

                    System.out.println(
                            metadata.getFileName()
                                    + " | " + health
                    );

                    switch (health) {

                        case HEALTHY -> {
                            // No repair required
                        }

                        case DEGRADED -> {

                            System.out.println(
                                    "Starting automatic repair...");

                            int repaired =
                                    engine.repairFile(fileId);

                            System.out.println(
                                    "Repaired shards: " + repaired);
                        }

                        case UNRECOVERABLE -> {

                            System.err.println(
                                    "Unrecoverable file: "
                                            + fileId);
                        }

                        case UNKNOWN -> {

                            System.out.println(
                                    "Health unknown. Retry next cycle.");
                        }
                    }

                } catch (Exception e) {

                    System.err.println(
                            "File health check failed: "
                                    + fileId
                                    + " | " + e);
                }
            }

        } catch (Exception e) {

            System.err.println(
                    "Background scan failed: " + e);
        }
    }

    // Stop periodic monitoring
    public synchronized void stop() {

        if (task != null) {

            task.cancel(false);

            task = null;
        }

        System.out.println(
                "Self-healing scheduler stopped");
    }

    // Check scheduler status
    public synchronized boolean isRunning() {

        return task != null && !task.isDone();
    }

    // Release background thread
    @Override
    public synchronized void close() {

        stop();

        scheduler.shutdown();

        try {

            if (!scheduler.awaitTermination(
                    10, TimeUnit.SECONDS)) {

                scheduler.shutdownNow();
            }

        } catch (InterruptedException e) {

            scheduler.shutdownNow();

            Thread.currentThread().interrupt();
        }
    }
}
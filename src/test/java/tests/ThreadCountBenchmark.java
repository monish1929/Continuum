package tests;

import continuum.service.StorageEngine;
import java.nio.file.Path;

public class ThreadCountBenchmark {

    public static void main(String[] args) throws Exception {

        StorageEngine engine = new StorageEngine(
            Path.of("storage"),
            4 * 1024 * 1024
        );

        String fileId = "d97fba5b-fdf5-46ee-8670-2f7b177f9d97";

        int[] threadCounts = {1, 2, 4, 8, 16};

        System.out.println(
            "Available processors: " +
            Runtime.getRuntime().availableProcessors()
        );

        for (int count : threadCounts) {

            // Warm-up
            engine.verifyFileParallel(fileId, count);

            double total = 0;

            for (int i = 0; i < 5; i++) {

                long start = System.nanoTime();

                var report =
                    engine.verifyFileParallel(fileId, count);

                long end = System.nanoTime();

                if (!report.isHealthy()) {
                    throw new IllegalStateException(
                        "Verification failed"
                    );
                }

                total += (end - start) / 1_000_000.0;
            }

            System.out.printf(
                "%d threads: %.2f ms%n",
                count,
                total / 5
            );
        }
    }
}
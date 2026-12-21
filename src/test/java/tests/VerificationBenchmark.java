package tests;

import continuum.service.StorageEngine;
import continuum.model.IntegrityReport;
import java.nio.file.Path;

public class VerificationBenchmark {

    public static void main(String[] args) throws Exception {

        StorageEngine engine = new StorageEngine(
            Path.of("storage"),
            4 * 1024 * 1024
        );

        String fileId = "cb8d97ea-9687-4b62-9395-cc0862b6c004";

        // Warm-up
        engine.verifyFileDetailed(fileId);
        engine.verifyFileParallel(fileId, 4);

        int iterations = 5;

        double sequentialTotal = 0;
        double parallelTotal = 0;

        for (int i = 0; i < iterations; i++) {

            long start = System.nanoTime();

            IntegrityReport sequential =
                engine.verifyFileDetailed(fileId);

            long end = System.nanoTime();

            sequentialTotal +=
                (end - start) / 1_000_000.0;

            start = System.nanoTime();

            IntegrityReport parallel =
                engine.verifyFileParallel(fileId, 4);

            end = System.nanoTime();

            parallelTotal +=
                (end - start) / 1_000_000.0;

            if (!sequential.isHealthy() || !parallel.isHealthy()) {
                throw new IllegalStateException(
                    "Verification failed"
                );
            }
        }

        double sequentialAvg = sequentialTotal / iterations;
        double parallelAvg = parallelTotal / iterations;

        System.out.printf(
            "Sequential average: %.2f ms%n",
            sequentialAvg
        );

        System.out.printf(
            "Parallel average: %.2f ms%n",
            parallelAvg
        );

        System.out.printf(
            "Speedup: %.2fx%n",
            sequentialAvg / parallelAvg
        );
    }
}
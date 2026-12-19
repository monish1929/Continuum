package tests;

import continuum.service.StorageEngine;
import continuum.model.IntegrityReport;
import java.nio.file.Path;

public class ParallelVerificationTest {

    public static void main(String[] args) throws Exception {

        StorageEngine engine = new StorageEngine(
            Path.of("storage"),
            4 * 1024 * 1024
        );

        String fileId =
            "d97fba5b-fdf5-46ee-8670-2f7b177f9d97";

        IntegrityReport report =
            engine.verifyFileParallel(fileId, 4);

        System.out.println("Total chunks: " + report.getTotalChunks());
        System.out.println("Healthy: " + report.getHealthyChunks());
        System.out.println("Corrupted: " + report.getCorruptedChunks());
        System.out.println("Missing: " + report.getMissingChunks());
        System.out.println("Errors: " + report.getErrorChunks());
        System.out.println("Overall healthy: " + report.isHealthy());
    }
}
package tests;

import continuum.service.StorageEngine;
import continuum.model.IntegrityReport;
import continuum.model.ChunkVerificationResult;

import java.nio.file.Path;

public class IntegrityReportTest {

    public static void main(String[] args)
            throws Exception {

        StorageEngine engine = new StorageEngine(
            Path.of("storage"),
            4 * 1024 * 1024
        );

        String fileId =
            "d97fba5b-fdf5-46ee-8670-2f7b177f9d97";

        IntegrityReport report =
            engine.verifyFileDetailed(fileId);

        System.out.println("==========================");
        System.out.println("    INTEGRITY REPORT");
        System.out.println("==========================");

        System.out.println("File ID: " + report.getFileId());

        System.out.println(
            "Total chunks: " + report.getTotalChunks()
        );

        System.out.println(
            "Healthy chunks: " + report.getHealthyChunks()
        );

        System.out.println(
            "Corrupted chunks: " + report.getCorruptedChunks()
        );

        System.out.println(
            "Missing chunks: " + report.getMissingChunks()
        );

        System.out.println(
            "Error chunks: " + report.getErrorChunks()
        );

        System.out.printf(
            "Health percentage: %.2f%%%n",
            report.getHealthPercentage()
        );

        System.out.println(
            "Overall healthy: " + report.isHealthy()
        );

        System.out.println("\nChunk details:");

        for (ChunkVerificationResult result :
                report.getResults()) {

            System.out.println(
                "Chunk " + result.chunkIndex()
                + " | " + result.status()
                + " | " + result.message()
            );
        }
    }
}
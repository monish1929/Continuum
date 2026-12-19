package tests;

import continuum.service.ChunkManager;
import java.nio.file.Path;

public class StreamingHashTest {

    public static void main(String[] args) throws Exception {

        ChunkManager manager = new ChunkManager(
            Path.of("storage/chunks"),
            4 * 1024 * 1024
        );

        String fileId =
            "d97fba5b-fdf5-46ee-8670-2f7b177f9d97";

        String expectedHash =
            "e5b844cc57f57094ea4585e235f36c78c1cd222262bb89d53c94dcb4d6b3e55d";

        String actualHash =
            manager.calculateFileHash(fileId, 3);

        System.out.println("Expected: " + expectedHash);
        System.out.println("Actual:   " + actualHash);

        System.out.println(
            "Integrity verified: " +
            expectedHash.equals(actualHash)
        );
    }
}
package tests;

import continuum.node.HttpStorageNode;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

public class HttpStorageNodeTest {

    public static void main(String[] args) throws Exception {

        HttpStorageNode node = new HttpStorageNode(
                "node-1",
                "http://localhost:8081"
        );

        String fileId = UUID.randomUUID().toString();

        byte[] data = "Hello Continuum"
                .getBytes(StandardCharsets.UTF_8);

        node.storeChunk(fileId, 0, data, data.length);

        System.out.println("Upload successful");

        System.out.println(
                "Exists: " + node.chunkExists(fileId, 0)
        );

        System.out.println(
                "Size: " + node.getChunkSize(fileId, 0)
        );

        try (var stream = node.openChunk(fileId, 0)) {

            System.out.println(
                    "Retrieved: " + new String(
                            stream.readAllBytes(),
                            StandardCharsets.UTF_8
                    )
            );
        }

        node.deleteChunk(fileId, 0);

        System.out.println("Deletion successful");

        System.out.println(
                "Exists after deletion: " +
                        node.chunkExists(fileId, 0)
        );
    }
}
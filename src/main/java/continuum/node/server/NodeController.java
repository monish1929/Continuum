package continuum.node.server;

import continuum.node.StorageNode;

import org.springframework.web.bind.annotation.*;

import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;

import jakarta.servlet.http.HttpServletRequest;
import java.io.InputStream;
import java.nio.file.NoSuchFileException;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import org.springframework.web.bind.annotation.DeleteMapping;
import continuum.model.NodeCapacity;
@RestController
public class NodeController {

    private final StorageNode storageNode;
    private static final int MAX_CHUNK_SIZE = 4 * 1024 * 1024;
    public NodeController(StorageNode storageNode) {

        this.storageNode = storageNode;
    }

    @GetMapping("/health")
    public Map<String, String> health() {

        return Map.of(
                "status", "UP",
                "nodeId", storageNode.getNodeId()
        );
    }
    @GetMapping("/capacity")
    public NodeCapacity capacity() throws IOException {

        return storageNode.getCapacity();
    }
    @PutMapping(
            value = "/chunks/{fileId}/{index}",
            consumes = MediaType.APPLICATION_OCTET_STREAM_VALUE
    )
    public ResponseEntity<Void> storeChunk(
            @PathVariable("fileId") String fileId,
            @PathVariable("index") int index,
            HttpServletRequest request) throws IOException {

        byte[] data = request.getInputStream()
                .readNBytes(MAX_CHUNK_SIZE + 1);

        if (data.length == 0) {
            return ResponseEntity.badRequest().build();
        }

        if (data.length > MAX_CHUNK_SIZE) {
            return ResponseEntity.status(413).build();
        }

        try {

            storageNode.storeChunk(fileId, index, data, data.length
            );

            return ResponseEntity.status(HttpStatus.CREATED).build();

        } catch (FileAlreadyExistsException e) {

            return ResponseEntity.status(HttpStatus.CONFLICT).build();

        } catch (IllegalArgumentException e) {

            return ResponseEntity.badRequest().build();
        }
    }
    @GetMapping(
            value = "/chunks/{fileId}/{index}",
            produces = MediaType.APPLICATION_OCTET_STREAM_VALUE
    )
    public ResponseEntity<byte[]> getChunk(
            @PathVariable("fileId") String fileId,
            @PathVariable("index") int index
    ) throws IOException {

        try (InputStream fis =
                     storageNode.openChunk(fileId, index)) {

            byte[] data = fis.readNBytes(MAX_CHUNK_SIZE + 1);

            if (data.length > MAX_CHUNK_SIZE || data.length == 0) {
                throw new IOException("Invalid stored chunk size");
            }

            return ResponseEntity.ok()
                    .contentType(
                            MediaType.APPLICATION_OCTET_STREAM
                    )
                    .contentLength(data.length)
                    .body(data);

        } catch (NoSuchFileException e) {

            return ResponseEntity.notFound().build();

        } catch (IllegalArgumentException e) {

            return ResponseEntity.badRequest().build();
        }
    }
    @RequestMapping(
            value = "/chunks/{fileId}/{index}",
            method = RequestMethod.HEAD
    )
    public ResponseEntity<Void> headChunk(
            @PathVariable("fileId") String fileId,
            @PathVariable("index") int index
    ) throws IOException {

        try {

            long size = storageNode.getChunkSize(fileId, index);

            return ResponseEntity.ok()
                    .contentType(
                            MediaType.APPLICATION_OCTET_STREAM
                    )
                    .contentLength(size)
                    .build();

        } catch (NoSuchFileException e) {

            return ResponseEntity.notFound().build();

        } catch (IllegalArgumentException e) {

            return ResponseEntity.badRequest().build();
        }
    }
    @DeleteMapping("/chunks/{fileId}/{index}")
    public ResponseEntity<Void> deleteChunk(
            @PathVariable("fileId") String fileId,
            @PathVariable("index") int index
    ) throws IOException {

        try {

            storageNode.deleteChunk(fileId, index);

            return ResponseEntity.noContent().build();

        } catch (IllegalArgumentException e) {

            return ResponseEntity.badRequest().build();
        }
    }

}
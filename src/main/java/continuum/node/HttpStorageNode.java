package continuum.node;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.NoSuchFileException;
import java.time.Duration;
import java.util.UUID;
import continuum.model.NodeCapacity;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.core.JacksonException;
public class HttpStorageNode implements StorageNode {

    private final String nodeId;
    private final URI baseUri;
    private final HttpClient client;
    private static final ObjectMapper mapper = new ObjectMapper();
    public HttpStorageNode(String nodeId, String baseUrl) {

        if (nodeId == null || nodeId.isBlank()) {
            throw new IllegalArgumentException("Invalid node ID");
        }

        this.nodeId = nodeId;
        this.baseUri = URI.create(baseUrl);

        if (baseUri.getHost() == null ||
                (!"http".equals(baseUri.getScheme()) &&
                        !"https".equals(baseUri.getScheme()))) {
            throw new IllegalArgumentException("Invalid node URL");
        }

        this.client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3))
                .build();
    }

    @Override
    public String getNodeId() {
        return nodeId;
    }

    private URI chunkUri(String fileId, int chunkIndex) {

        if (fileId == null ||
                !UUID.fromString(fileId).toString().equals(fileId)) {
            throw new IllegalArgumentException("Invalid file ID");
        }

        if (chunkIndex < 0) {
            throw new IllegalArgumentException("Invalid chunk index");
        }

        return baseUri.resolve(
                "/chunks/" + fileId + "/" + chunkIndex
        );
    }

    private <T> HttpResponse<T> send(
            HttpRequest request,
            HttpResponse.BodyHandler<T> handler
    ) throws IOException {

        try {

            return client.send(request, handler);

        } catch (InterruptedException e) {

            Thread.currentThread().interrupt();

            throw new IOException("HTTP request interrupted", e);
        }
    }

    @Override
    public void storeChunk(
            String fileId,
            int chunkIndex,
            byte[] data,
            int length
    ) throws IOException {

        if (data == null || length <= 0 || length > data.length) {
            throw new IllegalArgumentException("Invalid chunk data");
        }

        HttpRequest request = HttpRequest.newBuilder()
                .uri(chunkUri(fileId, chunkIndex))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/octet-stream")
                .PUT(HttpRequest.BodyPublishers.ofByteArray(
                        data, 0, length
                ))
                .build();

        HttpResponse<Void> response = send(
                request,
                HttpResponse.BodyHandlers.discarding()
        );

        if (response.statusCode() == 409) {
            throw new FileAlreadyExistsException(request.uri().toString());
        }

        if (response.statusCode() != 201) {
            throw new IOException(
                    "Chunk upload failed: " + response.statusCode()
            );
        }
    }

    @Override
    public InputStream openChunk(String fileId, int chunkIndex)
            throws IOException {

        HttpRequest request = HttpRequest.newBuilder()
                .uri(chunkUri(fileId, chunkIndex))
                .timeout(Duration.ofSeconds(10))
                .GET()
                .build();

        HttpResponse<InputStream> response = send(
                request,
                HttpResponse.BodyHandlers.ofInputStream()
        );

        if (response.statusCode() == 200) {
            return response.body();
        }

        response.body().close();

        if (response.statusCode() == 404) {
            throw new NoSuchFileException(request.uri().toString());
        }

        throw new IOException(
                "Chunk retrieval failed: " + response.statusCode()
        );
    }

    private HttpResponse<Void> headChunk(
            String fileId,
            int chunkIndex
    ) throws IOException {

        HttpRequest request = HttpRequest.newBuilder()
                .uri(chunkUri(fileId, chunkIndex))
                .timeout(Duration.ofSeconds(10))
                .method("HEAD", HttpRequest.BodyPublishers.noBody())
                .build();

        return send(
                request,
                HttpResponse.BodyHandlers.discarding()
        );
    }

    @Override
    public long getChunkSize(String fileId, int chunkIndex)
            throws IOException {

        HttpResponse<Void> response =
                headChunk(fileId, chunkIndex);

        if (response.statusCode() == 404) {
            throw new NoSuchFileException(fileId + "/" + chunkIndex);
        }

        if (response.statusCode() != 200) {
            throw new IOException(
                    "Size check failed: " + response.statusCode()
            );
        }

        return response.headers()
                .firstValueAsLong("Content-Length")
                .orElseThrow(() ->
                        new IOException("Content-Length missing")
                );
    }

    @Override
    public boolean chunkExists(String fileId, int chunkIndex)
            throws IOException {

        HttpResponse<Void> response =
                headChunk(fileId, chunkIndex);

        if (response.statusCode() == 200) {
            return true;
        }

        if (response.statusCode() == 404) {
            return false;
        }

        throw new IOException(
                "Existence check failed: " + response.statusCode()
        );
    }

    @Override
    public void deleteChunk(String fileId, int chunkIndex)
            throws IOException {

        HttpRequest request = HttpRequest.newBuilder()
                .uri(chunkUri(fileId, chunkIndex))
                .timeout(Duration.ofSeconds(10))
                .DELETE()
                .build();

        HttpResponse<Void> response = send(
                request,
                HttpResponse.BodyHandlers.discarding()
        );

        if (response.statusCode() != 204) {
            throw new IOException(
                    "Chunk deletion failed: " + response.statusCode()
            );
        }
    }
    @Override
    public boolean isReachable() throws IOException {

        HttpRequest request = HttpRequest.newBuilder()
                .uri(baseUri.resolve("/health"))
                .timeout(Duration.ofSeconds(3))
                .GET()
                .build();

        HttpResponse<Void> response = send(
                request,
                HttpResponse.BodyHandlers.discarding()
        );

        return response.statusCode() == 200;
    }
    @Override
    public NodeCapacity getCapacity() throws IOException {

        HttpRequest request = HttpRequest.newBuilder()
                .uri(baseUri.resolve("/capacity"))
                .timeout(Duration.ofSeconds(5))
                .GET()
                .build();

        try {

            HttpResponse<String> response = client.send(
                    request,
                    HttpResponse.BodyHandlers.ofString()
            );

            if (response.statusCode() != 200) {

                throw new IOException(
                        "Capacity request failed for " + nodeId);
            }

            NodeCapacity capacity = mapper.readValue(
                    response.body(),
                    NodeCapacity.class
            );

            if (capacity == null ||
                    !nodeId.equals(capacity.nodeId())) {

                throw new IOException("Node ID mismatch");
            }

            return capacity;

        } catch (InterruptedException e) {

            Thread.currentThread().interrupt();

            throw new IOException(
                    "Capacity request interrupted", e);

        } catch (JacksonException e) {

            throw new IOException(
                    "Invalid capacity response", e);
        }
    }
}
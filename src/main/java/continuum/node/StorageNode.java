package continuum.node;

import java.io.IOException;
import java.io.InputStream;
import continuum.model.NodeCapacity;
public interface StorageNode {

    String getNodeId();

    void storeChunk(
            String fileId,
            int chunkIndex,
            byte[] data,
            int length
    ) throws IOException;

    InputStream openChunk(
            String fileId,
            int chunkIndex
    ) throws IOException;

    long getChunkSize(
            String fileId,
            int chunkIndex
    ) throws IOException;

    boolean chunkExists(
            String fileId,
            int chunkIndex
    ) throws IOException;

    void deleteChunk(
            String fileId,
            int chunkIndex
    ) throws IOException;
    boolean isReachable() throws IOException;
    default NodeCapacity getCapacity() throws IOException {

        throw new IOException(
                "Capacity monitoring is not supported");
    }
}
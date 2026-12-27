package continuum.redundancy;

import java.util.List;
import java.util.Arrays;
import java.util.ArrayList;
public final class XorParity {

    private XorParity() {
    }

    public static byte[] generateParity(
            List<byte[]> chunks) {

        if (chunks == null || chunks.size() < 2) {

            throw new IllegalArgumentException(
                    "At least two chunks required");
        }

        if (chunks.get(0) == null) {
            throw new IllegalArgumentException(
                    "Invalid chunk");
        }

        int length = chunks.get(0).length;

        byte[] parity = new byte[length];

        for (byte[] chunk : chunks) {

            if (chunk == null || chunk.length != length) {

                throw new IllegalArgumentException(
                        "All chunks must have equal size");
            }

            for (int i = 0; i < length; i++) {

                parity[i] ^= chunk[i];
            }
        }

        return parity;
    }

    public static byte[] recoverMissing(
            byte[] parity,
            List<byte[]> availableChunks) {

        if (parity == null ||
                availableChunks == null ||
                availableChunks.isEmpty()) {

            throw new IllegalArgumentException(
                    "Invalid recovery data");
        }

        // Start with a copy of parity
        byte[] recovered = parity.clone();

        for (byte[] chunk : availableChunks) {

            if (chunk == null ||
                    chunk.length != parity.length) {

                throw new IllegalArgumentException(
                        "Chunk size mismatch");
            }

            for (int i = 0; i < recovered.length; i++) {

                recovered[i] ^= chunk[i];
            }
        }

        return recovered;
    }
    public static byte[] generatePaddedParity(
            List<byte[]> chunks) {

        if (chunks == null || chunks.size() < 2) {

            throw new IllegalArgumentException(
                    "At least two chunks required");
        }

        int maxLength = 0;

        for (byte[] chunk : chunks) {

            if (chunk == null) {
                throw new IllegalArgumentException(
                        "Invalid chunk");
            }

            maxLength = Math.max(maxLength, chunk.length);
        }

        List<byte[]> paddedChunks = new ArrayList<>();

        for (byte[] chunk : chunks) {

            paddedChunks.add(
                    Arrays.copyOf(chunk, maxLength)
            );
        }

        return generateParity(paddedChunks);
    }
    public static byte[] recoverPaddedMissing(
            byte[] parity,
            List<byte[]> availableChunks,
            int originalLength) {

        if (parity == null ||
                availableChunks == null ||
                availableChunks.isEmpty()) {

            throw new IllegalArgumentException(
                    "Invalid recovery data");
        }

        if (originalLength <= 0 ||
                originalLength > parity.length) {

            throw new IllegalArgumentException(
                    "Invalid original chunk length");
        }

        List<byte[]> paddedChunks = new ArrayList<>();

        for (byte[] chunk : availableChunks) {

            if (chunk == null ||
                    chunk.length > parity.length) {

                throw new IllegalArgumentException(
                        "Invalid available chunk");
            }

            paddedChunks.add(
                    Arrays.copyOf(chunk, parity.length)
            );
        }

        byte[] recovered = recoverMissing(
                parity, paddedChunks
        );

        // Remove padding
        return Arrays.copyOf(recovered, originalLength);
    }
}

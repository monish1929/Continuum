package continuum.util;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

public final class HashUtils {

    private static final int BUFFER_SIZE = 8192;

    private HashUtils() {
    }

    public static String sha256(Path file)
            throws IOException, NoSuchAlgorithmException {

        MessageDigest md = MessageDigest.getInstance("SHA-256");

        byte[] buffer = new byte[BUFFER_SIZE];

        try (InputStream fis = Files.newInputStream(file)) {

            while (true) {

                int bytesRead = fis.read(buffer);

                if (bytesRead == -1) {
                    break;
                }

                md.update(buffer, 0, bytesRead);
            }
        }

        byte[] hash = md.digest();

        return HexFormat.of().formatHex(hash);
    }

    public static String sha256(byte[] data)
            throws NoSuchAlgorithmException {

        MessageDigest md = MessageDigest.getInstance("SHA-256");

        md.update(data);

        byte[] hash = md.digest();

        return HexFormat.of().formatHex(hash);
    }

    public static String sha256(byte[] data, int length)
            throws NoSuchAlgorithmException {

        if (data == null) {
            throw new IllegalArgumentException("Data cannot be null");
        }

        if (length < 0 || length > data.length) {
            throw new IllegalArgumentException("Invalid length");
        }

        MessageDigest md = MessageDigest.getInstance("SHA-256");

        md.update(data, 0, length);

        byte[] hash = md.digest();

        return HexFormat.of().formatHex(hash);
    }
}
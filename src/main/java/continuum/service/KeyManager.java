package continuum.service;

import javax.crypto.SecretKey;
import java.security.Key;
import java.security.KeyStore;
import java.security.GeneralSecurityException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.StandardCopyOption;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

public class KeyManager {

    private final Path keyStorePath;
    private final char[] password;
    private final KeyStore keyStore;

    public KeyManager(Path keyStorePath, char[] password)
            throws GeneralSecurityException {

        if (password == null || password.length == 0) {
            throw new IllegalArgumentException(
                    "KeyStore password is required");
        }

        this.keyStorePath =
                keyStorePath.toAbsolutePath().normalize();

        this.password = password.clone();

        this.keyStore = KeyStore.getInstance("PKCS12");
    }

    // Create a new KeyStore
    public synchronized void initialize()
            throws IOException, GeneralSecurityException {

        Files.createDirectories(keyStorePath.getParent());

        keyStore.load(null, password);

        try (OutputStream os = Files.newOutputStream(
                keyStorePath,
                StandardOpenOption.CREATE_NEW,
                StandardOpenOption.WRITE)) {

            keyStore.store(os, password);
        }
    }

    // Load an existing KeyStore
    public synchronized void load()
            throws IOException, GeneralSecurityException {

        try (InputStream is =
                     Files.newInputStream(keyStorePath)) {

            keyStore.load(is, password);
        }
    }

    // Save an encryption key
    public synchronized void saveKey(String fileId, SecretKey key)
            throws IOException, GeneralSecurityException {

        load();

        if (keyStore.containsAlias(fileId)) {
            throw new GeneralSecurityException(
                    "Key already exists for this file");
        }

        keyStore.setKeyEntry(
                fileId,
                key,
                password,
                null
        );

        persist();
    }

    // Retrieve an encryption key
    public synchronized SecretKey getKey(String fileId)
            throws IOException, GeneralSecurityException {

        load();

        Key key = keyStore.getKey(fileId, password);

        if (!(key instanceof SecretKey)) {
            throw new GeneralSecurityException(
                    "Encryption key not found: " + fileId);
        }

        return (SecretKey) key;
    }
    public synchronized void deleteKey(String fileId)
            throws IOException, GeneralSecurityException {

        load();

        if (keyStore.containsAlias(fileId)) {

            keyStore.deleteEntry(fileId);

            persist();
        }
    }
    // Persist KeyStore using atomic file replacement
    private void persist()
            throws IOException, GeneralSecurityException {

        Path temporary = Files.createTempFile(
                keyStorePath.getParent(),
                "keystore-",
                ".tmp"
        );

        try {

            try (OutputStream os =
                         Files.newOutputStream(temporary)) {

                keyStore.store(os, password);
            }

            Files.move(
                    temporary,
                    keyStorePath,
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING
            );

        } finally {

            Files.deleteIfExists(temporary);
        }
    }
}
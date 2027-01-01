package continuum.coordinator.config;

import continuum.allocation.RoundRobinAllocator;
import continuum.node.HttpStorageNode;
import continuum.node.NodeRegistry;
import continuum.service.KeyManager;
import continuum.service.StorageEngine;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;

@Configuration
public class StorageConfig {

    @Bean
    public NodeRegistry nodeRegistry(
            @Value("${continuum.nodes.urls}")
            String[] urls) {

        NodeRegistry registry = new NodeRegistry();

        for (int i = 0; i < urls.length; i++) {

            String nodeId = "node-" + (i + 1);

            HttpStorageNode node = new HttpStorageNode(
                    nodeId,
                    urls[i].trim()
            );

            registry.registerNode(node);
        }

        return registry;
    }

    @Bean
    public StorageEngine storageEngine(
            NodeRegistry registry,

            @Value("${continuum.storage.root}")
            String storageRoot,

            @Value("${continuum.storage.chunk-size}")
            int chunkSize

    ) throws IOException {

        return new StorageEngine(
                Path.of(storageRoot),
                chunkSize,
                registry,
                new RoundRobinAllocator()
        );
    }

    @Bean
    public KeyManager keyManager(

            @Value("${continuum.keystore.path}")
            String keyStorePath,

            @Value("${continuum.keystore.password}")
            String password,

            StorageEngine storageEngine

    ) throws IOException, GeneralSecurityException {

        Path path = Path.of(keyStorePath);

        KeyManager manager = new KeyManager(
                path,
                password.toCharArray()
        );

        if (Files.exists(path)) {

            // Load previously stored encryption keys
            manager.load();

        } else {

            // Prevent silently replacing a missing KeyStore
            if (!storageEngine.listFiles().isEmpty()) {

                throw new IOException(
                        "KeyStore missing while stored files exist");
            }

            // First application startup
            manager.initialize();
        }

        return manager;
    }
}

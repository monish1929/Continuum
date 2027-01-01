package continuum.node.server;

import continuum.node.LocalStorageNode;
import continuum.node.StorageNode;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.beans.factory.annotation.Value;

import java.io.IOException;
import java.nio.file.Path;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
@SpringBootApplication(
        exclude = DataSourceAutoConfiguration.class
)
public class StorageNodeApplication {

    public static void main(String[] args) {

        SpringApplication.run(
                StorageNodeApplication.class, args
        );
    }

    @Bean
    public StorageNode storageNode(
            @Value("${continuum.node.id}") String nodeId,
            @Value("${continuum.node.storage-root}") String root
    ) throws IOException {

        return new LocalStorageNode(
                nodeId,
                Path.of(root)
        );
    }
}
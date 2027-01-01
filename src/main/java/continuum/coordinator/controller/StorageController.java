package continuum.coordinator.controller;

import continuum.model.NodeCapacity;
import continuum.node.NodeRegistry;
import continuum.node.StorageNode;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

@RestController
@RequestMapping("/api/storage")
public class StorageController {

    private final NodeRegistry nodeRegistry;

    public StorageController(NodeRegistry nodeRegistry) {

        this.nodeRegistry = nodeRegistry;
    }

    public record NodeResponse(
            String nodeId,
            String status,
            Long totalBytes,
            Long availableBytes,
            Double availablePercentage
    ) {}

    @GetMapping("/nodes")
    public List<NodeResponse> getNodes() {

        List<NodeResponse> result = new ArrayList<>();

        for (StorageNode node : nodeRegistry.getAllNodes()) {

            try {

                NodeCapacity capacity = node.getCapacity();

                result.add(
                        new NodeResponse(
                                node.getNodeId(),
                                "UP",
                                capacity.totalBytes(),
                                capacity.availableBytes(),
                                capacity.availablePercentage()
                        )
                );

            } catch (IOException e) {

                result.add(
                        new NodeResponse(
                                node.getNodeId(),
                                "UNAVAILABLE",
                                null,
                                null,
                                null
                        )
                );
            }
        }

        return result;
    }
}
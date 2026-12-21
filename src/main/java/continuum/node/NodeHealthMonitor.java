package continuum.node;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public class NodeHealthMonitor implements AutoCloseable {

    private final NodeRegistry registry;

    private final Map<String, NodeHealthStatus> statuses =
            new ConcurrentHashMap<>();

    private final ScheduledExecutorService scheduler =
            Executors.newSingleThreadScheduledExecutor();

    private boolean started = false;

    public NodeHealthMonitor(NodeRegistry registry) {
        this.registry = registry;
    }

    public synchronized void start() {

        if (started) {
            return;
        }

        scheduler.scheduleWithFixedDelay(
                this::checkNodes,
                0,
                3,
                TimeUnit.SECONDS
        );

        started = true;
    }

    private void checkNodes() {

        for (StorageNode node : registry.getAllNodes()) {

            try {

                boolean reachable = node.isReachable();

                statuses.put(
                        node.getNodeId(),
                        reachable
                                ? NodeHealthStatus.UP
                                : NodeHealthStatus.UNAVAILABLE
                );

            } catch (IOException | RuntimeException e) {

                statuses.put(
                        node.getNodeId(),
                        NodeHealthStatus.UNAVAILABLE
                );
            }
        }
    }

    public NodeHealthStatus getStatus(String nodeId) {

        return statuses.getOrDefault(
                nodeId,
                NodeHealthStatus.UNKNOWN
        );
    }

    @Override
    public void close() {

        scheduler.shutdownNow();
        scheduler.close();
    }
}
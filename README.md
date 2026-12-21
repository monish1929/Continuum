## Version 3.0.0 — Distributed Storage Engine

### Implemented Features

- Distributed storage node abstraction
- Thread-safe node registry
- Round Robin chunk allocation
- Distributed file upload and reconstruction
- Node-aware file manifests
- HTTP-based storage communication
- Spring Boot storage node REST APIs
- Parallel distributed integrity verification
- Periodic node health monitoring
- Health-aware storage allocation
- Docker containerization
- Persistent storage volumes
- Docker Compose cluster orchestration

### Storage Node Endpoints

| Method | Endpoint | Purpose |
|--------|----------|---------|
| GET | /health | Node health |
| PUT | /chunks/{fileId}/{index} | Store chunk |
| GET | /chunks/{fileId}/{index} | Retrieve chunk |
| HEAD | /chunks/{fileId}/{index} | Chunk information |
| DELETE | /chunks/{fileId}/{index} | Delete chunk |

### Start the Distributed Cluster

Build the executable JAR using Maven.

    mvn clean package

Build the Docker image.

    docker build -t continuum-node:3.0.0 .

Start the cluster.

    docker compose up -d

### Storage Nodes

- Node 1: localhost:8081
- Node 2: localhost:8082
- Node 3: localhost:8083

### Current Limitations

- No replication or erasure coding yet.
- No automatic repair of permanently lost chunks.
- Health checks cannot guarantee future node availability.
- All nodes are simulated on a single physical machine.
- Authentication and encryption are not yet implemented.
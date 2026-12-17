# Continuum
# Continuum

**Policy-Driven Personal Storage and Self-Healing Recovery System**

Continuum is a storage system designed to evolve into a distributed, fault-tolerant platform that allows users to store, protect and recover their data across multiple devices.

## Current Version — V1.0.0

Local Storage Engine

V1 establishes the foundational storage architecture using pure Java without external dependencies.

## Implemented Features

- File upload using fixed-size chunking
- File reconstruction and download
- UUID-based file identification
- SHA-256 integrity verification
- Persistent file metadata
- File listing and deletion
- Temporary-file-based verified downloads
- Atomic metadata publishing on supported filesystems
- Best-effort failed upload rollback
- File ID validation
- Interactive command-line interface

## Technology Stack

- Java 21
- Java NIO
- Java I/O Streams
- Java Security API
- Java Properties
- Local filesystem

## Architecture

```text
Command Line Interface
          |
     StorageEngine
          |
  +-------+--------+
  |       |        |
Chunk   Metadata  Hash
Manager Manager   Utils
  |       |
Local Filesystem
```

## Getting Started

### Prerequisites

- JDK 21 or compatible newer version
- Git

### Compile

```bash
javac -d out -sourcepath src src/continuum/Main.java
```

### Run

```bash
java -cp out continuum.Main
```

## Available Operations

1. Upload file
2. Download file
3. List stored files
4. Delete file
5. Verify file integrity
6. Exit

## Storage Design

Files are divided into 4 MiB chunks. Each uploaded file receives a unique UUID, and its metadata is persisted in a separate properties file.

SHA-256 hashes are used to detect changes to reconstructed file contents.

## Development Roadmap

| Version | Milestone |
|---|---|
| V1 | Local storage engine |
| V2 | Fragment-based storage |
| V3 | Distributed storage nodes |
| V4 | Encryption, replication and erasure coding |
| V5 | Self-healing and automatic recovery |
| V6 | Adaptive protection policies and failure simulation |
| V7 | Full-stack application, monitoring and deployment |

## Current Limitations

- Single-machine storage
- No automatic recovery or redundancy
- No encryption
- No concurrent operation guarantees
- No transactional deletion or crash recovery
- Additional edge-case and performance testing required

## Project Status

V1 core functionality implemented and manually tested. Further development is in progress.

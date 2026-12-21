package tests;

import continuum.model.FileManifest;
import continuum.model.ChunkMetadata;
import continuum.service.MetadataManager;

import java.nio.file.Path;

public class ManifestTest {

    public static void main(String[] args) throws Exception {

        MetadataManager manager = new MetadataManager(
            Path.of("storage", "metadata")
        );

        FileManifest manifest = manager.loadManifest(
            "d97fba5b-fdf5-46ee-8670-2f7b177f9d97"
        );

        System.out.println("File: " +
            manifest.getFileMetadata().getFileName());

        for (ChunkMetadata chunk : manifest.getChunks()) {

            System.out.println("Index: " + chunk.getChunkIndex());
            System.out.println("Size: " + chunk.getChunkSize());
            System.out.println("Hash: " + chunk.getChunkHash());
            System.out.println("--------------------");
        }
    }
}
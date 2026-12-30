package com.insulator.model;

import com.insulator.visual.OnnxYoloDetector;
import com.insulator.visual.VisualException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.*;

class ModelWeightsTest {
    @TempDir Path data;

    private Path artifact(String folder) throws Exception {
        try (var files = Files.list(Path.of("../artifacts", folder))) {
            return files.filter(f -> f.toString().endsWith(".onnx")).findFirst().orElseThrow();
        }
    }

    private String digest(Path path) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path)));
    }

    @Test void resolvesEarlierTrainingEvenWhenStartupFileIsDifferent() throws Exception {
        Path startup = artifact("d0-coco");
        Path trained = artifact("smoke-singleclass");
        String sha = digest(trained);
        Path folder = Files.createDirectories(data.resolve("training/old/output/deployment"));
        Path deployed = Files.copy(trained, folder.resolve(sha + ".onnx"));
        try (var detector = new OnnxYoloDetector(startup, false, data, data)) {
            detector.verifyWeights(sha);
            String incompatible = digest(startup);
            var error = assertThrows(VisualException.class, () -> detector.verifyWeights(incompatible));
            assertTrue(error.getMessage().contains("单类"));
            detector.verifyWeights(sha);
            Files.writeString(deployed, "corrupt");
            assertEquals("MODEL_HASH_MISMATCH", assertThrows(VisualException.class,
                    () -> detector.verifyWeights(sha)).getMessage());
        }
    }

    @Test void supportsOriginalFileAndRejectsMissingVersions() throws Exception {
        Path original = Files.copy(artifact("smoke-singleclass"), data.resolve("original.onnx"));
        try (var detector = new OnnxYoloDetector(original, false, data, data)) {
            detector.verifyWeights(digest(original));
            assertThrows(VisualException.class, () -> detector.verifyWeights("0".repeat(64)));
        }
    }
}

package verify;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.insulator.visual.OnnxYoloDetector;
import com.insulator.visual.dto.DetectParams;
import com.insulator.visual.dto.RawBox;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="INSULATOR_PARITY_REFERENCE", matches=".+")
class ParityTest {
    record Box(List<Double> xyxy, double score) {
        double coordinateError(RawBox actual) {
            return Math.max(Math.max(Math.abs(xyxy.get(0)-actual.x1()),Math.abs(xyxy.get(1)-actual.y1())),
                    Math.max(Math.abs(xyxy.get(2)-actual.x2()),Math.abs(xyxy.get(3)-actual.y2())));
        }
    }
    record Reference(String modelSha256, String imageSha256, double scoreThreshold,
                     double iouThreshold, List<Box> boxes) {}

    @Test void matchesUltralyticsOnTheSameImage() throws Exception {
        Path image=Path.of(System.getenv("INSULATOR_PARITY_IMAGE"));
        Path model=Path.of(System.getenv("INSULATOR_PARITY_MODEL"));
        var reference=new ObjectMapper().readValue(Path.of(System.getenv("INSULATOR_PARITY_REFERENCE")).toFile(),Reference.class);
        assertEquals(reference.imageSha256(),HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(image))));
        try (var detector=new OnnxYoloDetector(model,false)) {
            detector.verifyWeights(reference.modelSha256());
            var params=new DetectParams(1,"PARITY",1280,reference.scoreThreshold(),reference.iouThreshold());
            var actual=new ArrayList<>(detector.detect(image,params));
            assertFalse(reference.boxes().isEmpty());
            assertEquals(reference.boxes().size(),actual.size());
            double maxDistance=0, maxScoreError=0;
            for (Box expected:reference.boxes()) {
                RawBox match=actual.stream().min(Comparator.comparingDouble(expected::coordinateError)).orElseThrow();
                maxDistance=Math.max(maxDistance,expected.coordinateError(match));
                maxScoreError=Math.max(maxScoreError,Math.abs(expected.score()-match.score()));
                actual.remove(match);
            }
            System.out.printf("Python/Java: %d boxes, max coordinate difference %.3f px, max score difference %.6f%n",
                    reference.boxes().size(),maxDistance,maxScoreError);
            assertTrue(maxDistance<=2,"original-image coordinates");
            assertTrue(maxScoreError<=.01,"scores");
        }
    }
}

package verify;
import ai.onnxruntime.*;
import org.junit.jupiter.api.Test;
import java.nio.FloatBuffer;
import java.nio.file.*;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
class PretrainedTest {
    @Test void cpuSmoke() throws Exception {
        Path model;
        try(var paths=Files.list(Path.of("../artifacts/d0-coco"))) {model=paths.filter(p->p.toString().endsWith(".onnx")).findFirst().orElseThrow();}
        var env=OrtEnvironment.getEnvironment();
        try(var opts=new OrtSession.SessionOptions();
            var session=env.createSession(model.toString(),opts);
            var input=OnnxTensor.createTensor(env,FloatBuffer.allocate(3*1280*1280),new long[]{1,3,1280,1280});
            var result=session.run(Map.of(session.getInputNames().iterator().next(),input))){
            var output=(OnnxTensor)result.get(0);
            assertArrayEquals(new long[]{1,84,33600},output.getInfo().getShape());
            assertTrue(Float.isFinite(output.getFloatBuffer().get(0)));
        }
    }
}


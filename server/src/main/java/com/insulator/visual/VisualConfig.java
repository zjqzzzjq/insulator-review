package com.insulator.visual;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.scheduling.annotation.EnableScheduling;
import java.nio.file.Path;

@Configuration
@EnableScheduling
public class VisualConfig {
    @Bean
    public OfflineJsonEngine offlineJsonEngine(
            @Value("${visual.offline-dir:${app.file-root}/offline}") String directory,ObjectMapper json) {
        return new OfflineJsonEngine(Path.of(directory),json);
    }
    @Bean(destroyMethod="close")
    public OnnxYoloDetector onnxYoloDetector(
            @Value("${visual.model-path:${app.file-root}/model/yolo26n-insulator.onnx}") String path,
            @Value("${app.file-root}") String dataRoot,
            @Value("${training.project:.}") String project,
            @Value("${visual.input-size:1280}") int inputSize,
            @Value("${visual.estimate-sheds:false}") boolean estimateSheds) {
        if (inputSize!=1280) throw new IllegalArgumentException("部署模型固定使用 1280 像素输入");
        return new OnnxYoloDetector(Path.of(path),estimateSheds,Path.of(dataRoot),Path.of(project));
    }

    @Bean(destroyMethod="") @Primary
    public VisualEngine visualEngine(@Value("${visual.engine:offline}") String name,
                                     OfflineJsonEngine offline, OnnxYoloDetector onnx) {
        return switch (name) {
            case "offline" -> offline;
            case "onnx" -> onnx;
            default -> throw new IllegalArgumentException("未知的 visual.engine: "+name);
        };
    }
}


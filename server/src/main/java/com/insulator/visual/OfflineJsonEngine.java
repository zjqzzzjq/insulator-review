package com.insulator.visual;

import com.fasterxml.jackson.databind.*;
import com.insulator.visual.dto.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;

public final class OfflineJsonEngine implements VisualEngine {
    private final Path directory;
    private final ObjectMapper json;

    public OfflineJsonEngine(Path directory,ObjectMapper json) {
        this.directory=directory;
        this.json=json.copy().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }
    @Override public String code() { return "offline"; }

    @Override public List<RawBox> detect(Path imagePath,DetectParams params) {
        Path file=directory.resolve(params.imageId()+".json");
        try { return parse(Files.readString(file)); }
        catch (IOException ex) { throw new VisualException("离线结果文件无法读取："+file.getFileName(),ex); }
    }

    public List<RawBox> parse(String text) {
        try {
            JsonNode array=json.readTree(Objects.requireNonNull(text));
            if (array==null || !array.isArray()) throw new IllegalArgumentException("需要检测框数组");
            var boxes=new ArrayList<RawBox>();
            for (JsonNode item:array) {
                JsonNode score=item.path("score");
                if (!score.isNumber()) throw new IllegalArgumentException("score 需要数值");
                boxes.add(new RawBox(item.path("classCode").asText(),score.doubleValue(),
                        integer(item,"x1"),integer(item,"y1"),integer(item,"x2"),integer(item,"y2"),
                        item.path("estShedCnt").isMissingNode() || item.path("estShedCnt").isNull()
                                ? null : integer(item,"estShedCnt")));
            }
            return List.copyOf(boxes);
        } catch (IOException | IllegalArgumentException | NullPointerException ex) {
            throw new VisualException("离线 JSON 格式或检测框字段无效",ex);
        }
    }
    private static int integer(JsonNode item,String name) {
        JsonNode value=item.path(name);
        if (!value.isIntegralNumber() || !value.canConvertToInt()) throw new IllegalArgumentException(name);
        return value.intValue();
    }
}


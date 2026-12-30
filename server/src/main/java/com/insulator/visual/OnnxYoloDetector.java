package com.insulator.visual;

import ai.onnxruntime.*;
import com.insulator.visual.dto.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.*;
import java.security.*;
import java.util.*;

public final class OnnxYoloDetector implements VisualEngine, AutoCloseable {
    private final Path model;
    private final Path dataRoot;
    private final Path project;
    private final boolean estimateSheds;
    private OrtSession session;
    private String loadedDigest;

    public OnnxYoloDetector(Path model,boolean estimateSheds) {
        this(model,estimateSheds,null,null);
    }

    public OnnxYoloDetector(Path model,boolean estimateSheds,Path dataRoot,Path project) {
        this.model=model;
        this.dataRoot=dataRoot;
        this.project=project;
        this.estimateSheds=estimateSheds;
    }
    @Override public String code() { return "onnx"; }

    // The configured file is a fallback for installations with a single, unnamed model.
    private byte[] weights(String expected) throws IOException, NoSuchAlgorithmException {
        if (expected==null || !expected.matches("[0-9a-f]{64}")) throw new VisualException("MODEL_HASH_MISMATCH");
        String file=expected+".onnx";
        Set<Path> candidates=new LinkedHashSet<>();
        if (dataRoot!=null) {
            candidates.add(dataRoot.resolve("model").resolve(file));
            candidates.add(project.resolve("artifacts/smoke-singleclass").resolve(file));
            Path jobs=dataRoot.resolve("training");
            if (Files.isDirectory(jobs)) {
                try (var dirs=Files.newDirectoryStream(jobs)) {
                    for (Path dir:dirs) candidates.add(dir.resolve("output/deployment").resolve(file));
                }
            }
        }
        candidates.add(model.resolveSibling(file));
        candidates.add(model);
        var sha=MessageDigest.getInstance("SHA-256");
        for (Path path:candidates) {
            if (!Files.isRegularFile(path)) continue;
            byte[] bytes=Files.readAllBytes(path);
            if (HexFormat.of().formatHex(sha.digest(bytes)).equals(expected)) return bytes;
        }
        throw new VisualException("MODEL_HASH_MISMATCH");
    }

    private static boolean matchesTensor(Map<String,NodeInfo> nodes,long... shape) {
        return nodes.size()==1 && nodes.values().iterator().next().getInfo() instanceof TensorInfo tensor
                && tensor.type==OnnxJavaType.FLOAT && Arrays.equals(tensor.getShape(),shape);
    }

    public synchronized void verifyWeights(String expected) {
        try {
            byte[] bytes=weights(expected);
            if (expected.equals(loadedDigest)) return;
            try (var options=new OrtSession.SessionOptions()) {
                options.setIntraOpNumThreads(Math.max(1,Math.min(4,Runtime.getRuntime().availableProcessors())));
                OrtSession replacement=OrtEnvironment.getEnvironment().createSession(bytes,options);
                try {
                    if (!matchesTensor(replacement.getInputInfo(),1,3,1280,1280)
                            || !matchesTensor(replacement.getOutputInfo(),1,5,33600)) {
                        throw new VisualException("需要 1280 像素输入、单类原始候选输出 [1,5,33600] 的 ONNX 模型");
                    }
                    if (session!=null) session.close();
                    session=replacement;
                    loadedDigest=expected;
                } finally {
                    if (session!=replacement) replacement.close();
                }
            }
        } catch (IOException | OrtException | NoSuchAlgorithmException ex) {
            throw new VisualException("ONNX 加载失败",ex);
        }
    }

    // A concurrent activation must not replace the session between verification and inference.
    public synchronized List<RawBox> detectWithWeights(String expected,Path imagePath,DetectParams params) {
        verifyWeights(expected);
        return detect(imagePath,params);
    }

    @Override public synchronized List<RawBox> detect(Path imagePath,DetectParams params) {
        if (session==null) throw new VisualException("推理前需要校验轮次对应的模型哈希");
        try {
            BufferedImage image=ImageIO.read(imagePath.toFile());
            if (image==null) throw new VisualException("无法解码巡检图像");
            int size=params.inputSize();
            Letterbox transform=Letterbox.fit(image.getWidth(),image.getHeight(),size);
            try (OnnxTensor tensor=OnnxTensor.createTensor(OrtEnvironment.getEnvironment(),transform.pixels(image),new long[]{1,3,size,size});
                 OrtSession.Result output=session.run(Map.of(session.getInputNames().iterator().next(),tensor))) {
                if (!(output.get(0).getValue() instanceof float[][][] data) || data.length!=1 ||
                        data[0].length!=5 || data[0][0].length!=21*(size/32)*(size/32)) {
                    throw new VisualException("期望单类原始候选输出 [1,5,N]，请核对导出清单");
                }
                var boxes=decode(data[0],transform,params);
                if (!estimateSheds) return boxes;
                return boxes.stream().map(b -> new RawBox(b.classCode(),b.score(),b.x1(),b.y1(),b.x2(),b.y2(),
                        ShedCountEstimator.estimate(image,b))).toList();
            }
        } catch (IOException | OrtException ex) { throw new VisualException("ONNX 推理失败",ex); }
    }

    static List<RawBox> decode(float[][] out,Letterbox t,DetectParams p) {
        var candidates=new ArrayList<Nms.Candidate>();
        for (int i=0;i<out[0].length;i++) {
            double cx=out[0][i],cy=out[1][i],w=out[2][i],h=out[3][i],score=out[4][i];
            if (!Double.isFinite(cx+cy+w+h+score) || w<=0 || h<=0 || score<p.scoreThreshold() || score>1) continue;
            candidates.add(new Nms.Candidate(cx-w/2,cy-h/2,cx+w/2,cy+h/2,score));
        }
        var boxes=new ArrayList<RawBox>();
        for (var b:Nms.keep(candidates,p.iouThreshold())) {
            int x1=t.originalX(b.left()),x2=t.originalX(b.right());
            int y1=t.originalY(b.top()),y2=t.originalY(b.bottom());
            if (x1<x2 && y1<y2) boxes.add(new RawBox("STRING",b.score(),x1,y1,x2,y2,null));
        }
        return List.copyOf(boxes);
    }
    @Override public synchronized void close() throws OrtException {
        if (session!=null) session.close();
        session=null;
        loadedDigest=null;
    }
}


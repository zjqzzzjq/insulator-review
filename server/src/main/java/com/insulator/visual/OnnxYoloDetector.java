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
    private final boolean estimateSheds;
    private OrtSession session;
    private String loadedDigest;

    public OnnxYoloDetector(Path model,boolean estimateSheds) {
        this.model=model;
        this.estimateSheds=estimateSheds;
    }
    @Override public String code() { return "onnx"; }

    /** The scheduler passes the digest of the model version bound to this run. */
    public synchronized void verifyWeights(String expected) {
        try {
            byte[] bytes=Files.readAllBytes(model);
            String hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
            if (!hash.equals(expected)) throw new VisualException("MODEL_HASH_MISMATCH");
            if (hash.equals(loadedDigest)) return;
            try (var options=new OrtSession.SessionOptions()) {
                options.setIntraOpNumThreads(Math.max(1,Math.min(4,Runtime.getRuntime().availableProcessors())));
                OrtSession replacement=OrtEnvironment.getEnvironment().createSession(bytes,options);
                if (session!=null) session.close();
                session=replacement;
                loadedDigest=hash;
            }
        } catch (IOException | OrtException | NoSuchAlgorithmException ex) {
            throw new VisualException("ONNX 加载失败",ex);
        }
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


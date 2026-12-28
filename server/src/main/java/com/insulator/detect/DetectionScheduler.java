package com.insulator.detect;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.insulator.proc.ProcDao;
import com.insulator.visual.*;
import com.insulator.visual.dto.*;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import java.nio.file.Path;
import java.util.List;
import java.util.Timer;
import java.util.TimerTask;

@Component
public class DetectionScheduler {
    private static final Logger log=LoggerFactory.getLogger(DetectionScheduler.class);
    private final RunService runs;
    private final ProcDao proc;
    private final OfflineJsonEngine offline;
    private final OnnxYoloDetector onnx;
    private final ObjectMapper json;
    private final Path root;
    private final double iou;
    private Timer timeoutClock;

    public DetectionScheduler(RunService runs,ProcDao proc,OfflineJsonEngine offline,OnnxYoloDetector onnx,
                              ObjectMapper json,@Value("${app.file-root}") String root,
                              @Value("${visual.iou-threshold:0.45}") double iou) {
        this.runs=runs; this.proc=proc; this.offline=offline; this.onnx=onnx;
        this.json=json; this.root=Path.of(root).toAbsolutePath().normalize(); this.iou=iou;
    }

    @PostConstruct
    void startTimeoutChecks() {
        // A blocked native inference must not prevent the database deadline from expiring.
        timeoutClock=new Timer("detection-timeouts",true);
        timeoutClock.schedule(new TimerTask() {
            @Override public void run() {
                try {
                    runs.expireTimedOutRuns();
                } catch (RuntimeException ex) {
                    log.error("检测超时扫描失败",ex);
                }
            }
        },0,30_000);
    }

    @PreDestroy
    void stopTimeoutChecks() {
        timeoutClock.cancel();
    }
    @Scheduled(fixedDelayString="${visual.poll-ms:2000}")
    public void poll() {
        RunService.Job job=runs.claimOne();
        if (job==null) return;
        try {
            var params=new DetectParams(job.imageId(),job.modelCode(),job.inputSize(),job.scoreThreshold(),iou);
            Path path=root.resolve(job.fileKey()).normalize();
            if (!path.startsWith(root)) throw new VisualException("非法图像路径");
            List<RawBox> boxes;
            if (job.resultSource().equals("ONLINE")) {
                Path actual=path.toRealPath();
                if (!actual.startsWith(root.toRealPath())) throw new VisualException("非法图像路径");
                onnx.verifyWeights(job.weightSha256());
                boxes=onnx.detect(actual,params);
            } else {
                boxes=offline.detect(path,params);
            }
            proc.finishRun(job.runId(),json.writeValueAsString(boxes));
        } catch (Exception ex) {
            log.warn("检测轮次 {} 执行失败",job.runId(),ex);
            runs.fail(job.runId(),"MODEL_HASH_MISMATCH".equals(ex.getMessage()),ex.getMessage());
        }
    }
}


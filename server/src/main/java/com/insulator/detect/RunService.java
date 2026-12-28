package com.insulator.detect;

import com.insulator.common.BizException;
import com.insulator.detect.mapper.DetectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

@Service
public class RunService {
    public record Brief(long imageId,long runId,String runState) {}
    public record Box(long boxId,String classCode,double score,int x1,int y1,int x2,int y2,Integer estShedCnt) {}
    public record Summary(long imageId,long runId,String runState,Long elapsedMs,String errorMsg) {}
    public record Detail(long imageId,long runId,String runState,Long elapsedMs,String errorMsg,List<Box> boxes) {}
    public record ImageStatus(long imageId,Long runId,String runState,Long elapsedMs,String errorMsg,int candidateCnt) {}
    public record Items<T>(List<T> items) {}
    public record Job(long runId,long imageId,String fileKey,String modelCode,int inputSize,double scoreThreshold,
                      String weightSha256,String resultSource) {}

    private final DetectMapper db;
    private final double threshold;
    private final String engine;

    public RunService(DetectMapper db,@Value("${visual.score-threshold:0.25}") double threshold,
                      @Value("${visual.engine:offline}") String engine) {
        if (!engine.equals("onnx") && !engine.equals("offline")) throw new IllegalArgumentException("visual.engine");
        this.db=db;
        this.threshold=threshold;
        this.engine=engine;
    }

    private long activeModel() {
        Long id=db.activeModel();
        if (id==null) throw new BizException(400,"请启用且仅启用一个已登记模型");
        return id;
    }
    private long taskOf(long image) {
        Long task=db.taskForImage(image);
        if (task==null) throw new BizException(400,"图像不存在");
        return task;
    }
    private void lockWritable(long task) {
        String state=db.lockTask(task);
        if (state==null) throw new BizException(400,"任务不存在");
        if (state.equals("ARCHIVED")) throw new BizException(-20009,"归档任务只读");
        if (state.equals("DRAFT")) throw new BizException(400,"请先开放任务");
    }
    @Transactional
    public Brief startImage(long image) { return startRun(image,activeModel(),threshold); }

    @Transactional
    public Brief startRun(long image,long model,double score) {
        long task=taskOf(image);
        lockWritable(task);
        if (db.modelExists(model)!=1) throw new BizException(400,"模型不存在");
        return create(task,image,model,score,false);
    }
    @Transactional
    public Items<Brief> startTask(long task) {
        lockWritable(task);
        long model=activeModel();
        List<Brief> items=new ArrayList<>();
        for (long image:db.missingImages(task)) items.add(create(task,image,model,threshold,false));
        return new Items<>(List.copyOf(items));
    }
    @Transactional
    public Brief beginImport(long image) {
        long task=taskOf(image);
        lockWritable(task);
        Brief run=create(task,image,activeModel(),threshold,true);
        if (db.claim(run.runId())!=1) throw new IllegalStateException("导入轮次领取失败");
        return run;
    }
    private Brief create(long task,long image,long model,double score,boolean imported) {
        if (!(score>=0 && score<=1)) throw new BizException(400,"检测阈值超出范围");
        score=Math.round(score*10000)/10000d;
        if (db.lockImage(image)==null) throw new BizException(400,"图像不存在");
        if (!imported) {
            Brief live=db.live(image,model,score);
            if (live!=null) return live;
        }
        int number=db.nextNumber(image);
        db.insert(image,number,model,score,imported || engine.equals("offline") ? "OFFLINE_IMPORT":"ONLINE");
        db.markDetecting(task);
        return db.inserted(image,number);
    }

    @Transactional
    public Job claimOne() {
        Long id=db.oldestPending();
        return id!=null && db.claim(id)==1 ? db.job(id) : null;
    }

    @Transactional
    public void expireTimedOutRuns() {
        db.expire();
    }

    @Transactional
    public void fail(long run,boolean permanent,String message) {
        String safe=message==null ? "检测失败":message;
        db.recordFailure(run,permanent?1:0,safe.substring(0,Math.min(500,safe.length())));
    }
    public Items<ImageStatus> statusByTask(long task) { return new Items<>(db.taskStatus(task)); }

    @Transactional(readOnly=true)
    public Detail statusByRun(long id) {
        Summary row=db.summary(id);
        if (row==null) throw new BizException(-20002,"轮次不存在");
        return new Detail(row.imageId(),id,row.runState(),row.elapsedMs(),row.errorMsg(),
                row.runState().equals("SUCCESS") ? db.boxes(id) : List.of());
    }
}


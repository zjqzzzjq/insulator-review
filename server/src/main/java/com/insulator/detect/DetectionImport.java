package com.insulator.detect;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.insulator.common.BizException;
import com.insulator.proc.ProcDao;
import com.insulator.visual.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DetectionImport {
    private final RunService runs;
    private final ProcDao proc;
    private final OfflineJsonEngine offline;
    private final ObjectMapper json;

    public DetectionImport(RunService runs,ProcDao proc,OfflineJsonEngine offline,ObjectMapper json) {
        this.runs=runs; this.proc=proc; this.offline=offline; this.json=json;
    }
    @Transactional
    public RunService.Brief submit(long image,String boxesJson) {
        String validated;
        try { validated=json.writeValueAsString(offline.parse(boxesJson)); }
        catch (VisualException | JsonProcessingException ex) { throw new BizException(400,"无效的离线检测数组"); }
        var run=runs.beginImport(image);
        proc.finishRun(run.runId(),validated);
        return new RunService.Brief(image,run.runId(),"SUCCESS");
    }
}


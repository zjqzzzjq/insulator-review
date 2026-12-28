package com.insulator.detect;

import com.insulator.common.*;
import com.insulator.security.RequireRole;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/detect")
public class DetectController {
    private final RunService runs;
    private final DetectionImport importer;
    public DetectController(RunService runs,DetectionImport importer) { this.runs=runs; this.importer=importer; }
    public record Start(Long imageId,Long taskId) {}
    public record Import(Long imageId,String boxesJson) {}

    private void check(Long individual,Long task) {
        if ((individual==null)==(task==null) || (individual!=null && individual<=0) || (task!=null && task<=0))
            throw new BizException(400,"必须指定且仅指定一个有效 ID");
    }
    @PostMapping("/start") @RequireRole({"INSPECTOR","ADMIN"})
    public Result<?> start(@RequestBody Start request) {
        check(request.imageId(),request.taskId());
        return Result.ok(request.imageId()!=null ? runs.startImage(request.imageId()) : runs.startTask(request.taskId()));
    }
    @GetMapping("/status")
    public Result<?> status(@RequestParam(name="runId",required=false) Long run,
                            @RequestParam(name="taskId",required=false) Long task) {
        check(run,task);
        return Result.ok(run!=null ? runs.statusByRun(run):runs.statusByTask(task));
    }
    @PostMapping("/import") @RequireRole({"INSPECTOR","ADMIN"})
    public Result<?> importBoxes(@RequestBody Import request) {
        check(request.imageId(),null);
        return Result.ok(importer.submit(request.imageId(),request.boxesJson()));
    }
}


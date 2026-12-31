package com.insulator.model;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.insulator.common.BizException;
import com.insulator.common.Result;
import com.insulator.security.RequireRole;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;

@RestController
@RequestMapping("/api/training")
@RequireRole("ADMIN")
public class TrainingController {
    public record Request(int epochs) {}
    private final Path project, jobs;
    private final String python, weights;
    private final ObjectMapper json;
    private final TrainingDevice.Monitor monitor;

    public TrainingController(ObjectMapper json, @Value("${app.file-root}") String dataRoot,
                              @Value("${training.project:.}") String project,
                              @Value("${training.python:python}") String python,
                              @Value("${training.weights:yolo26n.pt}") String weights) {
        this.json = json;
        this.project = Path.of(project).toAbsolutePath().normalize();
        this.jobs = Path.of(dataRoot).toAbsolutePath().resolve("training");
        this.python = python;
        this.weights = weights;
        this.monitor = new TrainingDevice.Monitor(json, python);
    }

    @GetMapping("/device")
    public Result<TrainingDevice> device() {
        return Result.ok(monitor.sample());
    }

    @GetMapping
    public Result<?> list() throws IOException {
        return Result.ok(recentJobs());
    }

    private List<ObjectNode> recentJobs() throws IOException {
        if (!Files.isDirectory(jobs)) return List.of();
        List<Path> directories;
        try (var stream = Files.list(jobs)) {
            directories = stream.filter(p -> Files.isRegularFile(p.resolve("job.json")))
                    .sorted(Comparator.reverseOrder()).limit(12).toList();
        }
        List<ObjectNode> rows = new ArrayList<>();
        for (Path dir : directories) rows.add(status(dir));
        return rows;
    }

    private ObjectNode status(Path dir) throws IOException {
        ObjectNode row = (ObjectNode) json.readTree(dir.resolve("job.json").toFile());
        Path progress = dir.resolve("progress.json");
        if (Files.isRegularFile(progress)) row.setAll((ObjectNode) json.readTree(progress.toFile()));
        if (active(row)) {
            boolean alive = ProcessHandle.of(row.path("pid").asLong(-1)).filter(ProcessHandle::isAlive)
                    .filter(p -> p.info().startInstant().map(t -> t.toString().equals(row.path("processStart").asText())).orElse(true))
                    .isPresent();
            if (!alive) {
                row.put("state", "FAILED");
                row.put("error", "训练进程已退出。请检查训练环境及日志：" + dir.resolve("training.log"));
            }
        }
        return row;
    }

    private static boolean active(ObjectNode row) {
        return Set.of("STARTING", "RUNNING").contains(row.path("state").asText());
    }

    private void save(Path dir, ObjectNode metadata) throws IOException {
        Path temp = dir.resolve("job.tmp");
        json.writeValue(temp.toFile(), metadata);
        Files.move(temp, dir.resolve("job.json"), StandardCopyOption.ATOMIC_MOVE);
    }

    @PostMapping
    public synchronized Result<?> start(@RequestBody Request request) throws IOException {
        if (request.epochs() < 1 || request.epochs() > 80) throw new BizException(400, "轮数范围为 1 至 80");
        Path data = project.resolve("python/dataset/data.yaml");
        if (!Files.isRegularFile(data) || !Files.isDirectory(data.resolveSibling("images").resolve("train")))
            throw new BizException(400, "请先恢复 python/dataset 训练图片");
        Files.createDirectories(jobs);
        try (var channel = FileChannel.open(jobs.resolve("start.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
             var lock = channel.tryLock()) {
            if (lock == null || recentJobs().stream().anyMatch(TrainingController::active))
                throw new BizException(409, "已有训练正在运行");
            String id = System.currentTimeMillis() + "-" + UUID.randomUUID();
            Path dir = Files.createDirectory(jobs.resolve(id));
            ObjectNode row = json.createObjectNode().put("id", id).put("epochs", request.epochs())
                    .put("started", Instant.now().toString()).put("state", "STARTING").put("directory", dir.toString());
            var command = new ProcessBuilder(python, "-u", project.resolve("python/train_yolo.py").toString(),
                    "--data", data.toString(), "--output", dir.resolve("output").toString(), "--weights", weights,
                    "--epochs", String.valueOf(request.epochs()), "--batch", "4", "--workers", "0", "--device", "auto",
                    "--status-file", dir.resolve("progress.json").toString());
            command.directory(dir.toFile()).redirectErrorStream(true).redirectOutput(dir.resolve("training.log").toFile());
            TrainingDevice.configurePython(command);
            Process process;
            try {
                process = command.start();
            } catch (IOException error) {
                row.put("state", "FAILED").put("error", "无法启动训练 Python：" + python);
                save(dir, row);
                throw new BizException(400, row.get("error").asText());
            }
            row.put("pid", process.pid());
            process.info().startInstant().ifPresent(t -> row.put("processStart", t.toString()));
            try {
                save(dir, row);
            } catch (IOException e) {
                process.destroyForcibly();
                throw e;
            }
            return Result.ok(row);
        } catch (OverlappingFileLockException e) {
            throw new BizException(409, "已有训练正在启动");
        }
    }
}

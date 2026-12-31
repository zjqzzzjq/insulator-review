package com.insulator.model;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

record TrainingDevice(String device, String name, String cuda, Integer usedMiB,
                      Integer totalMiB, Integer utilization) {
    private static Integer counter(String field, int max) {
        try {
            int value = Integer.parseInt(field.strip());
            return value >= 0 && value <= max ? value : null;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    TrainingDevice withCounters(String output) {
        var fields = output.strip().split(",", -1);
        if (fields.length != 3) return this;
        return new TrainingDevice(device, name, cuda, counter(fields[0], Integer.MAX_VALUE),
                counter(fields[1], Integer.MAX_VALUE), counter(fields[2], 100));
    }

    static final class Monitor {
        // Same auto selection as train_yolo.py. CUDA_VISIBLE_DEVICES can remap index 0.
        private static final String PROBE = """
                import json, torch
                p = torch.cuda.get_device_properties(0) if torch.cuda.is_available() else None
                print(json.dumps(dict(device='gpu' if p else 'cpu', name=p.name if p else None,
                    cuda=torch.version.cuda, uuid=str(getattr(p, 'uuid', '')))))
                """;
        private final ObjectMapper json;
        private final String python;
        private TrainingDevice hardware;
        private String gpuId;
        private long expires;

        Monitor(ObjectMapper json, String python) {
            this.json = json;
            this.python = python;
        }

        private static String output(ProcessBuilder builder, int seconds) {
            builder.environment().remove("DB_PASSWORD");
            builder.redirectError(ProcessBuilder.Redirect.DISCARD);
            try {
                Process process = builder.start();
                try {
                    if (!process.waitFor(seconds, TimeUnit.SECONDS) || process.exitValue() != 0) return "";
                    return new String(process.getInputStream().readNBytes(4096), StandardCharsets.UTF_8).strip();
                } finally {
                    if (process.isAlive()) process.destroyForcibly();
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            } catch (IOException ignored) {
                // Training records must remain accessible without Python or the NVIDIA driver.
            }
            return "";
        }

        private void probe() {
            var command = new ProcessBuilder(python, "-c", PROBE);
            configurePython(command);
            String result = output(command, 15);
            hardware = new TrainingDevice("unknown", null, null, null, null, null);
            expires = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
            if (result.isEmpty()) return;
            try {
                var info = json.readTree(result);
                String type = info.path("device").asText();
                if (!"gpu".equals(type) && !"cpu".equals(type)) return;
                hardware = new TrainingDevice(type, info.path("name").asText(null),
                        info.path("cuda").asText(null), null, null, null);
                String uuid = info.path("uuid").asText();
                gpuId = uuid.matches("[0-9a-fA-F-]{36}") ? "GPU-" + uuid : "0";
                expires = System.nanoTime() + TimeUnit.MINUTES.toNanos(5);
            } catch (IOException ignored) {
                // Retry a failed environment probe on the shorter interval.
            }
        }

        synchronized TrainingDevice sample() {
            if (hardware == null || System.nanoTime() - expires >= 0) probe();
            if (!"gpu".equals(hardware.device())) return hardware;
            var query = new ProcessBuilder("nvidia-smi", "-i", gpuId,
                    "--query-gpu=memory.used,memory.total,utilization.gpu",
                    "--format=csv,noheader,nounits");
            return hardware.withCounters(output(query, 3));
        }
    }

    static void configurePython(ProcessBuilder command) {
        command.environment().put("PYTHONUTF8", "1");
        command.environment().remove("DB_PASSWORD");
        String libraries = System.getenv("TRAINING_PYTHONPATH");
        if (libraries != null) command.environment().put("PYTHONPATH", libraries);
    }
}

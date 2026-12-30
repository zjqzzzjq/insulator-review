package com.insulator.model;

import com.insulator.common.BizException;
import com.insulator.common.JdbcIds;
import com.insulator.common.Result;
import com.insulator.common.Rows;
import com.insulator.security.RequireRole;
import com.insulator.visual.OnnxYoloDetector;
import com.insulator.visual.VisualException;
import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/model")
public class ModelController {
    private final JdbcTemplate jdbc;
    private final OnnxYoloDetector detector;

    public ModelController(JdbcTemplate jdbc, OnnxYoloDetector detector) {
        this.jdbc = jdbc;
        this.detector = detector;
    }

    @GetMapping("/list")
    public Result<?> list() {
        return Result.ok(jdbc.query("""
                SELECT model_id, model_code, model_version, model_kind, input_size, weight_sha256,
                       map50, is_active, registered_at
                FROM model_version ORDER BY registered_at DESC, model_id DESC
                """, (rs, n) -> Rows.map(rs)));
    }

    @PostMapping("/save")
    @RequireRole("ADMIN")
    @Transactional
    public Result<Long> save(@RequestBody Map<String, Object> body) {
        String code = text(body, "modelCode");
        String version = text(body, "modelVersion");
        String sha = text(body, "weightSha256").toLowerCase(Locale.ROOT);
        if (code.isBlank() || version.isBlank()) throw new BizException(400, "请填写模型编号和版本");
        if (body.get("modelKind") != null && !"DET".equalsIgnoreCase(text(body, "modelKind")))
            throw new BizException(400, "模型类型必须为 DET");
        if (!sha.matches("[0-9a-f]{64}")) throw new BizException(400, "模型必须提供实际权重 SHA-256");
        int size = Integer.parseInt(text(body, "inputSize"));
        if (size < 32 || size > 4096) throw new BizException(400, "模型输入尺寸超出范围");
        BigDecimal score = score(body.get("map50"));
        if (text(body, "modelId").isBlank()) {
            boolean activate = "Y".equalsIgnoreCase(text(body, "isActive"));
            if (activate) lockVersions();
            long id = JdbcIds.insert(jdbc, """
                    INSERT INTO model_version(model_code,model_version,model_kind,input_size,
                                              weight_sha256,map50,is_active,registered_at)
                    VALUES(?,?,'DET',?,?,?,'N',SYSTIMESTAMP)
                    """, "MODEL_ID", code, version, size, sha, score);
            if (activate) activate(id, sha, size);
            return Result.ok(id);
        }

        long id = Long.parseLong(text(body, "modelId"));
        Version previous = version(id);
        boolean changed = !previous.sha().equalsIgnoreCase(sha) || previous.size() != size;
        if (changed && (previous.active() || jdbc.queryForObject(
                "SELECT COUNT(*) FROM detection_run WHERE model_id=?", Long.class, id) > 0)) {
            throw new BizException(409, "启用中或已有检测记录的版本需要保留原权重和尺寸，请登记新版本");
        }
        if (!changed && !body.containsKey("map50")) score = previous.score();
        jdbc.update("""
                UPDATE model_version SET model_code=?,model_version=?,input_size=?,weight_sha256=?,map50=?
                WHERE model_id=?
                """, code, version, size, sha, score, id);
        return Result.ok(id);
    }

    @PostMapping("/toggle")
    @RequireRole("ADMIN")
    @Transactional
    public Result<Void> toggle(@RequestBody Map<String, Object> body) {
        long id = Long.parseLong(text(body, "modelId"));
        String active = body.get("isActive") == null ? "N" : text(body, "isActive").toUpperCase(Locale.ROOT);
        if (!List.of("Y", "N").contains(active)) throw new BizException(400, "启用标记必须为 Y 或 N");
        lockVersions();
        Version selected = version(id);
        if ("Y".equals(active)) {
            activate(id, selected.sha(), selected.size());
        } else {
            jdbc.update("UPDATE model_version SET is_active='N' WHERE model_id=?", id);
        }
        return Result.ok();
    }

    private void lockVersions() {
        // Serialize both registration with activation and switching, even on an empty table.
        jdbc.execute("LOCK TABLE model_version IN SHARE ROW EXCLUSIVE MODE");
    }

    private record Version(String sha, int size, boolean active, BigDecimal score) {}

    private Version version(long id) {
        var versions = jdbc.query("""
                SELECT weight_sha256,input_size,is_active,map50 FROM model_version WHERE model_id=? FOR UPDATE
                """, (rs, n) -> new Version(rs.getString(1).trim().toLowerCase(Locale.ROOT), rs.getInt(2),
                "Y".equals(rs.getString(3)), rs.getBigDecimal(4)), id);
        if (versions.isEmpty()) throw new BizException(404, "模型版本不存在");
        return versions.getFirst();
    }

    private void activate(long id, String sha, int size) {
        if (size != 1280) throw new BizException(400, "当前检测器需要输入尺寸为 1280 的单类模型");
        try {
            detector.verifyWeights(sha);
        } catch (VisualException e) {
            String message = "MODEL_HASH_MISMATCH".equals(e.getMessage())
                    ? "找不到匹配的权重或文件校验失败。请检查数据目录下的 model/" + sha + ".onnx"
                    : e.getMessage();
            throw new BizException(409, message);
        }
        jdbc.update("UPDATE model_version SET is_active='N' WHERE is_active='Y' AND model_id<>?", id);
        jdbc.update("UPDATE model_version SET is_active='Y' WHERE model_id=?", id);
    }

    private static String text(Map<String, Object> body, String key) {
        Object value = body.get(key);
        return value == null ? "" : value.toString().trim();
    }

    private static BigDecimal score(Object value) {
        if (value == null) return null;
        try {
            var score = new BigDecimal(value.toString());
            if (score.signum() < 0 || score.compareTo(BigDecimal.ONE) > 0)
                throw new BizException(400, "map50 必须在 0 到 1 之间");
            return score;
        } catch (NumberFormatException ex) {
            throw new BizException(400, "map50 不合法");
        }
    }
}

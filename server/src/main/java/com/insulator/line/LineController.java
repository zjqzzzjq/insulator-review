package com.insulator.line;

import com.insulator.common.BizException;
import com.insulator.common.DbPaging;
import com.insulator.common.JdbcIds;
import com.insulator.common.Result;
import com.insulator.security.RequireRole;
import java.util.ArrayList;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/line")
public class LineController {
    private final JdbcTemplate jdbc;
    public LineController(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @GetMapping("/list")
    public Result<?> list(@RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String keyword, @RequestParam(required = false) String status) {
        var clauses = new ArrayList<String>(); var values = new ArrayList<Object>();
        if (keyword != null && !keyword.isBlank()) {
            clauses.add("(LOWER(line_code) LIKE ? OR LOWER(line_name) LIKE ? OR LOWER(start_station) LIKE ? OR LOWER(end_station) LIKE ?)");
            String pattern = "%" + keyword.trim().toLowerCase(java.util.Locale.ROOT) + "%";
            java.util.Collections.addAll(values, pattern, pattern, pattern, pattern);
        }
        if (status != null && !status.isBlank()) { clauses.add("status = ?"); values.add(status.trim().toUpperCase(java.util.Locale.ROOT)); }
        String base = "SELECT line_id,line_code,line_name,voltage_level,start_station,end_station,status FROM power_line" +
                (clauses.isEmpty() ? "" : " WHERE " + String.join(" AND ", clauses)) + " ORDER BY line_code";
        return Result.ok(DbPaging.query(jdbc, base, values, page, size));
    }

    @PostMapping("/save") @RequireRole("ADMIN")
    public Result<Long> save(@RequestBody Map<String, Object> body) {
        String code = required(body, "lineCode").toUpperCase(java.util.Locale.ROOT);
        String name = required(body, "lineName"); String status = value(body, "status", "ACTIVE");
        if (!java.util.Set.of("ACTIVE", "DISABLED").contains(status)) throw new BizException(400, "线路状态不合法");
        Object id = body.get("lineId");
        if (id == null || String.valueOf(id).isBlank()) {
            long newId = JdbcIds.insert(jdbc, "INSERT INTO power_line(line_code,line_name,voltage_level,start_station,end_station,status) VALUES(?,?,?,?,?,?)", "LINE_ID",
                    code, name, body.get("voltageLevel"), body.get("startStation"), body.get("endStation"), status);
            return Result.ok(newId);
        }
        long lineId = number(id);
        int changed = jdbc.update("UPDATE power_line SET line_code=?,line_name=?,voltage_level=?,start_station=?,end_station=?,status=? WHERE line_id=?",
                code, name, body.get("voltageLevel"), body.get("startStation"), body.get("endStation"), status, lineId);
        if (changed != 1) throw new BizException(404, "线路不存在");
        return Result.ok(lineId);
    }
    @PostMapping("/toggle") @RequireRole("ADMIN")
    public Result<Void> toggle(@RequestBody Map<String, Object> body) {
        String status = value(body, "status", "").toUpperCase(java.util.Locale.ROOT);
        if (!java.util.Set.of("ACTIVE", "DISABLED").contains(status)) throw new BizException(400, "线路状态不合法");
        if (jdbc.update("UPDATE power_line SET status=? WHERE line_id=?", status, number(body.get("lineId"))) != 1)
            throw new BizException(404, "线路不存在");
        return Result.ok();
    }
    private static String required(Map<String,Object> row, String key) { String v=value(row,key,"").trim(); if(v.isEmpty()) throw new BizException(400,"请填写"+key); return v; }
    private static String value(Map<String,Object> row,String key,String fallback){ Object v=row.get(key); return v==null?fallback:String.valueOf(v); }
    private static long number(Object value) { try { return Long.parseLong(String.valueOf(value)); } catch(Exception e) { throw new BizException(400,"线路 ID 不合法"); } }
}

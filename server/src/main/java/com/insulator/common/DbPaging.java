package com.insulator.common;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;

public final class DbPaging {
    private DbPaging() {}
    public static int page(Integer value) { return Math.max(1, value == null ? 1 : value); }
    public static int size(Integer value) { return Math.min(100, Math.max(1, value == null ? 20 : value)); }
    public static PageResult<Map<String, Object>> query(JdbcTemplate jdbc, String baseSql, List<Object> args,
            Integer requestedPage, Integer requestedSize) {
        int page = page(requestedPage), size = size(requestedSize);
        long count = jdbc.queryForObject("SELECT COUNT(*) FROM (" + baseSql + ")", Long.class, args.toArray());
        List<Map<String, Object>> rows = jdbc.query(
                "SELECT * FROM (" + baseSql + ") OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",
                (rs, rowNum) -> Rows.map(rs), append(args, (page - 1L) * size, size).toArray());
        return new PageResult<>(count, page, size, rows);
    }
    private static List<Object> append(List<Object> original, Object... values) {
        var result = new java.util.ArrayList<>(original);
        java.util.Collections.addAll(result, values);
        return result;
    }
    public static Map<String, Object> data(String key, Object value) {
        Map<String, Object> result = new LinkedHashMap<>(); result.put(key, value); return result;
    }
}

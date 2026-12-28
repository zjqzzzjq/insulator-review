package com.insulator.common;

import java.sql.Statement;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;

public final class JdbcIds {
    private JdbcIds() {}
    public static long insert(JdbcTemplate jdbc, String sql, String idColumn, Object... values) {
        GeneratedKeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var statement = connection.prepareStatement(sql, new String[]{idColumn});
            for (int index = 0; index < values.length; index++) statement.setObject(index + 1, values[index]);
            return statement;
        }, keys);
        Number key = keys.getKey();
        if (key != null) return key.longValue();
        var map = keys.getKeys();
        if (map != null) for (Object value : map.values()) if (value instanceof Number number) return number.longValue();
        throw new IllegalStateException("Oracle did not return the generated identity for " + idColumn);
    }
}

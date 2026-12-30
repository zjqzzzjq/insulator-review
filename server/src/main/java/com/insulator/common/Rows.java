package com.insulator.common;

import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Types;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

public final class Rows {
    private Rows() {}
    public static Map<String, Object> map(ResultSet rs) throws SQLException {
        ResultSetMetaData metadata = rs.getMetaData();
        Map<String, Object> row = new LinkedHashMap<>();
        for (int i = 1; i <= metadata.getColumnCount(); i++) {
            String label = metadata.getColumnLabel(i).toLowerCase(java.util.Locale.ROOT);
            StringBuilder key = new StringBuilder();
            boolean upper = false;
            for (char ch : label.toCharArray()) {
                if (ch == '_') upper = true;
                else { key.append(upper ? Character.toUpperCase(ch) : ch); upper = false; }
            }
            // Oracle exposes DATE as a timestamp by default. A task's planned day has no time zone.
            if ("planned_date".equals(label)) {
                row.put(key.toString(), rs.getObject(i, LocalDate.class));
            } else if (metadata.getColumnType(i) == Types.CLOB || metadata.getColumnType(i) == Types.NCLOB) {
                // Materialize text before the result set and its connection are closed.
                row.put(key.toString(), rs.getString(i));
            } else if (metadata.getColumnType(i) == Types.TIMESTAMP) {
                // Read zone-less wall times without exposing Oracle's proprietary TIMESTAMP to Jackson.
                row.put(key.toString(), rs.getObject(i, LocalDateTime.class));
            } else {
                row.put(key.toString(), rs.getObject(i));
            }
        }
        return row;
    }
}

package com.insulator.common;

import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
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
            row.put(key.toString(), rs.getObject(i));
        }
        return row;
    }
}

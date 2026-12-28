package com.insulator.common;

import java.util.Map;

public final class ErrorCode {
    private static final Map<Integer, String> MESSAGES = Map.ofEntries(
        Map.entry(-20001, "无复核权限"), Map.entry(-20002, "轮次状态非法"),
        Map.entry(-20003, "该轮次已被新检测轮次取代"), Map.entry(-20004, "该轮次已提交过复核"),
        Map.entry(-20005, "存在未处理的候选框或重复处理"), Map.entry(-20006, "明细引用了非本轮的框"),
        Map.entry(-20007, "人工框坐标非法"), Map.entry(-20008, "图级结论与明细数量矛盾"),
        Map.entry(-20009, "图像已归档，只读"), Map.entry(-20010, "轮次未处于 RUNNING，不能写入结果"),
        Map.entry(-20020, "任务状态不允许执行此操作"));
    private ErrorCode() {}
    public static String message(int code) { return MESSAGES.getOrDefault(code, "业务操作未通过数据库校验"); }
    public static int fromOracle(Throwable error) {
        for (Throwable current = error; current != null; current = current.getCause()) {
            if (current instanceof java.sql.SQLException sql) {
                int code = sql.getErrorCode();
                if (code >= 20000 && code <= 20099) return -code;
                if (code == 1) return 409;
            }
            String text = current.getMessage();
            if (text != null) {
                java.util.regex.Matcher match = java.util.regex.Pattern.compile("ORA-(20\\d{3})").matcher(text);
                if (match.find()) return -Integer.parseInt(match.group(1));
                if (text.contains("ORA-00001")) return 409;
            }
        }
        return 500;
    }
}

package com.insulator.visual.dto;

public record RawBox(String classCode, double score, int x1, int y1, int x2, int y2, Integer estShedCnt) {
    public RawBox {
        if (!"STRING".equals(classCode) || !Double.isFinite(score) || score < 0 || score > 1 ||
                x1 < 0 || y1 < 0 || x2 <= x1 || y2 <= y1 ||
                (estShedCnt != null && (estShedCnt < 0 || estShedCnt > 9999))) {
            throw new IllegalArgumentException("无效的绝缘子串检测框");
        }
    }
}


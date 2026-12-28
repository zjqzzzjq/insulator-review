package com.insulator.visual.dto;

public record DetectParams(long imageId, String modelCode, int inputSize,
                           double scoreThreshold, double iouThreshold) {
    public DetectParams {
        if (imageId < 1 || inputSize < 1 || !unit(scoreThreshold) || !unit(iouThreshold)) {
            throw new IllegalArgumentException("检测参数超出有效范围");
        }
    }

    private static boolean unit(double value) {
        return value >= 0 && value <= 1;
    }
}


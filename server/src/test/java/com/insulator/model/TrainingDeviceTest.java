package com.insulator.model;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TrainingDeviceTest {
    @Test void parsesZeroAndUnavailableCountersIndependently() {
        var gpu = new TrainingDevice("gpu", "RTX", "12.8", null, null, null);
        assertEquals(new TrainingDevice("gpu", "RTX", "12.8", 3256, 8151, 0),
                gpu.withCounters("3256, 8151, 0\r\n"));
        assertEquals(new TrainingDevice("gpu", "RTX", "12.8", 111, 8151, null),
                gpu.withCounters("111, 8151, [N/A]"));
        assertEquals(gpu, gpu.withCounters(""));
        assertEquals(gpu, gpu.withCounters("invalid, -1, 101"));
    }
}

package com.insulator.review;

public interface ProcDao {
    long startRun(long imageId, long modelId, double scoreThreshold);
    void finishRun(long runId, String boxesJson);
    long submitReview(long runId, long reviewerId, String verdict, String itemsJson, String note);
    String isArchivable(long taskId);
}

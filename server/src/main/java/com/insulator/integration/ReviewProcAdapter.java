package com.insulator.integration;

import com.insulator.proc.ProcDao;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

/** Supplies the detection module's transactional procedures to the desktop-facing services. */
@Primary
@Component
public class ReviewProcAdapter implements com.insulator.review.ProcDao {
    private final ProcDao procedures;

    public ReviewProcAdapter(ProcDao procedures) {
        this.procedures = procedures;
    }

    @Override
    public long startRun(long imageId, long modelId, double scoreThreshold) {
        return procedures.startRun(imageId, modelId, scoreThreshold);
    }

    @Override
    public void finishRun(long runId, String boxesJson) {
        procedures.finishRun(runId, boxesJson);
    }

    @Override
    public long submitReview(long runId, long reviewerId, String verdict, String itemsJson, String note) {
        return procedures.submitReview(runId, reviewerId, verdict, itemsJson, note);
    }

    @Override
    public String isArchivable(long taskId) {
        return procedures.isArchivable(taskId);
    }
}

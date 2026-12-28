package com.insulator.detect.mapper;

import com.insulator.detect.RunService.*;
import org.apache.ibatis.annotations.*;
import java.util.List;

@Mapper
public interface DetectMapper {
    Long taskForImage(@Param("id") long imageId);
    String lockTask(@Param("id") long taskId);
    Long lockImage(@Param("id") long imageId);
    Long activeModel();
    int modelExists(@Param("id") long modelId);
    List<Long> missingImages(@Param("id") long taskId);
    Brief live(@Param("image") long imageId,@Param("model") long modelId,@Param("threshold") double threshold);
    int nextNumber(@Param("id") long imageId);
    void insert(@Param("image") long imageId,@Param("number") int number,@Param("model") long modelId,
                @Param("threshold") double threshold,@Param("source") String source);
    Brief inserted(@Param("image") long imageId,@Param("number") int number);
    void markDetecting(@Param("id") long taskId);
    Long oldestPending();
    int claim(@Param("id") long runId);
    Job job(@Param("id") long runId);
    void recordFailure(@Param("id") long runId,@Param("stop") int stop,@Param("message") String message);
    int expire();
    List<ImageStatus> taskStatus(@Param("id") long taskId);
    List<Box> boxes(@Param("id") long runId);
    Summary summary(@Param("id") long runId);
}


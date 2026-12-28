package com.insulator.review;

import com.insulator.common.BizException;
import java.sql.Types;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcProcDao implements ProcDao {
    private final JdbcTemplate jdbc;
    public JdbcProcDao(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    @Override public long startRun(long imageId, long modelId, double threshold) {
        throw new UnsupportedOperationException("P_START_RUN is not part of the frozen database contract");
    }
    @Override public void finishRun(long runId, String boxesJson) {
        throw new UnsupportedOperationException("P_FINISH_RUN is not part of the frozen database contract");
    }
    @Override public long submitReview(long runId, long reviewerId, String verdict, String itemsJson, String note) {
        return jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<Long>) connection -> {
            try (var call = connection.prepareCall("BEGIN P_SUBMIT_REVIEW(?, ?, ?, ?, ?, ?); END;")) {
                call.setLong(1, runId); call.setLong(2, reviewerId); call.setString(3, verdict);
                call.setString(4, itemsJson); call.setString(5, note); call.registerOutParameter(6, Types.NUMERIC);
                call.execute(); return call.getLong(6);
            }
        });
    }
    @Override public String isArchivable(long taskId) {
        String result = jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<String>) connection -> {
            try (var call = connection.prepareCall("BEGIN ? := F_IS_ARCHIVABLE(?); END;")) {
                call.registerOutParameter(1, Types.VARCHAR); call.setLong(2, taskId); call.execute(); return call.getString(1);
            }
        });
        if (result == null) throw new BizException(500, "数据库没有返回任务归档结果");
        return result;
    }
}

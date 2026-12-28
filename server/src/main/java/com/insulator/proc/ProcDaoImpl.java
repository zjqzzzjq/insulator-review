package com.insulator.proc;

import com.insulator.common.BizException;
import com.insulator.detect.RunService;
import org.springframework.jdbc.core.*;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import java.io.StringReader;
import java.sql.*;

@Repository
public class ProcDaoImpl implements ProcDao {
    private final JdbcTemplate jdbc;
    private final RunService runs;

    public ProcDaoImpl(JdbcTemplate jdbc,RunService runs) { this.jdbc=jdbc; this.runs=runs; }

    @Override public long startRun(long image,long model,double threshold) {
        return runs.startRun(image,model,threshold).runId();
    }

    @Override @Transactional
    public void finishRun(long run,String boxes) {
        jdbc.execute((ConnectionCallback<Void>) connection -> {
            try (var call=connection.prepareCall("{call p_finish_run(?,?)}")) {
                call.setLong(1,run);
                setJson(call,2,boxes);
                call.execute();
                return null;
            } catch (SQLException e) { throw translate(e); }
        });
    }
    @Override @Transactional
    public long submitReview(long run,long reviewer,String verdict,String items,String note) {
        return jdbc.execute((ConnectionCallback<Long>) connection -> {
            try (var call=connection.prepareCall("{call p_submit_review(?,?,?,?,?,?)}")) {
                call.setLong(1,run);
                call.setLong(2,reviewer);
                call.setString(3,verdict);
                setJson(call,4,items);
                call.setString(5,note);
                call.registerOutParameter(6,Types.NUMERIC);
                call.execute();
                return call.getLong(6);
            } catch (SQLException e) { throw translate(e); }
        });
    }
    private static void setJson(CallableStatement call,int parameter,String value) throws SQLException {
        if (value==null) call.setNull(parameter,Types.CLOB);
        else call.setClob(parameter,new StringReader(value),value.length());
    }
    private static RuntimeException translate(SQLException e) throws SQLException {
        String message=switch(e.getErrorCode()) {
            case 20001 -> "无复核权限";
            case 20002 -> "检测轮次不存在或状态错误";
            case 20003 -> "请打开最新检测轮次";
            case 20004 -> "该轮次已提交复核";
            case 20005 -> "候选框未处理或重复处理";
            case 20006 -> "引用了其他轮次的框";
            case 20007 -> "检测框或复核坐标非法";
            case 20008 -> "复核结论、备注与明细不一致";
            case 20009 -> "已归档任务只读";
            case 20010 -> "轮次未处于运行中";
            case 20020 -> "非法任务状态迁移";
            default -> null;
        };
        if (message==null) throw e;
        return new BizException(-e.getErrorCode(),message);
    }
    @Override public String isArchivable(long task) {
        return jdbc.queryForObject("select f_is_archivable(?) from dual",String.class,task);
    }
}


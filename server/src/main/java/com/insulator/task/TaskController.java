package com.insulator.task;

import com.insulator.common.BizException;
import com.insulator.common.DbPaging;
import com.insulator.common.JdbcIds;
import com.insulator.common.Result;
import com.insulator.common.Rows;
import com.insulator.review.ProcDao;
import com.insulator.common.Constants;
import com.insulator.security.RequireRole;
import com.insulator.security.SessionUser;
import jakarta.servlet.http.HttpServletRequest;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController @RequestMapping("/api/task")
public class TaskController {
    // Keep the stored workflow state for write permissions and explicit archiving.
    // Display completion from reviews of the current successful runs.
    static final String PROGRESS_SQL = """
            SELECT p.*, CASE
                WHEN p.task_state='ARCHIVED' THEN 'ARCHIVED'
                WHEN EXISTS (
                    SELECT 1 FROM detection_run r
                    JOIN inspection_image i ON i.image_id=r.image_id
                    WHERE i.task_id=p.task_id AND r.run_state IN ('PENDING','RUNNING')
                ) THEN 'DETECTING'
                WHEN p.image_cnt>0 AND p.detected_cnt=p.image_cnt AND p.reviewed_cnt=p.image_cnt
                    THEN 'REVIEWED'
                ELSE p.task_state END AS display_state
            FROM v_task_progress p
            """;
    private final JdbcTemplate jdbc; private final ProcDao proc;
    public TaskController(JdbcTemplate jdbc, ProcDao proc) { this.jdbc=jdbc; this.proc=proc; }
    @GetMapping("/list")
    public Result<?> list(@RequestParam(required=false) Integer page,@RequestParam(required=false) Integer size,
            @RequestParam(required=false) Long lineId,@RequestParam(required=false) String state) {
        var clauses=new ArrayList<String>();var args=new ArrayList<Object>();
        if(lineId!=null){clauses.add("line_id=?");args.add(lineId);} if(state!=null&&!state.isBlank()){clauses.add("display_state=?");args.add(state);}
        String sql="SELECT * FROM ("+PROGRESS_SQL+")"+
                (clauses.isEmpty()?"":" WHERE "+String.join(" AND ",clauses))+" ORDER BY planned_date DESC,task_id DESC";
        return Result.ok(DbPaging.query(jdbc,sql,args,page,size));
    }
    @PostMapping("/create") @RequireRole({"ADMIN","INSPECTOR"}) @Transactional
    public Result<Long> create(@RequestBody Map<String,Object> body,HttpServletRequest request) {
        long lineId=number(body.get("lineId"));
        Integer exists=jdbc.queryForObject("SELECT COUNT(*) FROM power_line WHERE line_id=? AND status='ACTIVE'",Integer.class,lineId);
        if(exists==null||exists==0)throw new BizException(400,"请选择有效的启用线路");
        String type=value(body,"taskType","ROUTINE").toUpperCase(java.util.Locale.ROOT);
        if(!java.util.Set.of("ROUTINE","SPECIAL","FAULT").contains(type))throw new BizException(400,"任务类型不合法");
        LocalDate date=body.get("plannedDate")==null?LocalDate.now():LocalDate.parse(String.valueOf(body.get("plannedDate")));
        SessionUser user=(SessionUser)request.getSession(false).getAttribute(Constants.LOGIN_USER);
        String code="TK-"+java.time.LocalDate.now().format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE)+"-"+UUID.randomUUID().toString().substring(0,8).toUpperCase(java.util.Locale.ROOT);
        return Result.ok(JdbcIds.insert(jdbc,"INSERT INTO inspection_task(task_code,line_id,owner_id,task_type,planned_date,task_state,created_at) VALUES(?,?,?,?,?,'DRAFT',SYSTIMESTAMP)","TASK_ID",code,lineId,user.userId(),type,java.sql.Date.valueOf(date)));
    }
    @GetMapping("/{id}")
    public Result<?> detail(@PathVariable long id) {
        var tasks=jdbc.query("SELECT t.*,l.line_name FROM inspection_task t JOIN power_line l ON l.line_id=t.line_id WHERE t.task_id=?",(rs,n)->Rows.map(rs),id);
        if(tasks.isEmpty())throw new BizException(404,"任务不存在");
        var progress=jdbc.query("SELECT * FROM ("+PROGRESS_SQL+") WHERE task_id=?",(rs,n)->Rows.map(rs),id);
        var images=jdbc.query("SELECT i.image_id,i.file_key,i.thumb_key,i.pixel_width,i.pixel_height,i.captured_at,i.weather_code,i.quality_flag,c.run_id AS current_run_id,c.run_state,CASE WHEN v.review_id IS NULL THEN 'N' ELSE 'Y' END AS reviewed FROM inspection_image i LEFT JOIN (SELECT image_id,run_id,run_state,ROW_NUMBER() OVER(PARTITION BY image_id ORDER BY run_no DESC) rn FROM detection_run) c ON c.image_id=i.image_id AND c.rn=1 LEFT JOIN image_review v ON v.run_id=c.run_id WHERE i.task_id=? ORDER BY i.image_id",
                (rs,n)->Rows.map(rs),id);
        return Result.ok(Map.of("task",tasks.getFirst(),"progress",progress.isEmpty()?Map.of():progress.getFirst(),"images",images));
    }
    @PostMapping("/{id}/open") @RequireRole({"ADMIN","INSPECTOR"}) @Transactional
    public Result<Void> open(@PathVariable long id) {
        jdbc.queryForObject("SELECT task_id FROM inspection_task WHERE task_id=? FOR UPDATE",Long.class,id);
        if(jdbc.update("UPDATE inspection_task SET task_state='OPEN' WHERE task_id=? AND task_state='DRAFT'",id)!=1)throw new BizException(-20020,"只有草稿任务可以开始巡检");
        return Result.ok();
    }
    @PostMapping("/{id}/archive") @RequireRole({"ADMIN","INSPECTOR"}) @Transactional
    public Result<Void> archive(@PathVariable long id,HttpServletRequest request) {
        var task=jdbc.queryForList("SELECT task_id,task_state FROM inspection_task WHERE task_id=? FOR UPDATE",id);
        if(task.isEmpty())throw new BizException(404,"任务不存在");
        String current=String.valueOf(task.getFirst().get("TASK_STATE"));
        if("ARCHIVED".equals(current))throw new BizException(400,"任务已经归档");
        String result=proc.isArchivable(id);
        if(!"Y".equalsIgnoreCase(result))throw new BizException(400,result==null?"当前任务不可归档":result);
        if(jdbc.update("UPDATE inspection_task SET task_state='ARCHIVED',archived_at=SYSTIMESTAMP WHERE task_id=?",id)!=1)
            throw new BizException(400,"任务状态已改变，未能归档");
        SessionUser actor=(SessionUser)request.getSession(false).getAttribute(Constants.LOGIN_USER);
        jdbc.update("INSERT INTO audit_event(event_id,actor_id,event_type,target_type,target_id,occurred_at,detail_json) VALUES(audit_seq.NEXTVAL,?,'TASK_ARCHIVE','INSPECTION_TASK',?,SYSTIMESTAMP,?)",
                actor.userId(),id,"{\"taskId\":"+id+"}");
        return Result.ok();
    }
    private static String value(Map<String,Object>b,String k,String fallback){Object v=b.get(k);return v==null?fallback:String.valueOf(v);}
    private static long number(Object v){try{return Long.parseLong(String.valueOf(v));}catch(Exception e){throw new BizException(400,"任务 ID 不合法");}}
}

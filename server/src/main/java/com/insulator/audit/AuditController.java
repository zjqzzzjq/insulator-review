package com.insulator.audit;

import com.insulator.common.DbPaging;
import com.insulator.common.BizException;
import com.insulator.common.PageResult;
import com.insulator.common.Result;
import com.insulator.security.RequireRole;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.ArrayList;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController @RequestMapping("/api/audit") @RequireRole("ADMIN")
public class AuditController {
    private final JdbcTemplate jdbc;public AuditController(JdbcTemplate jdbc){this.jdbc=jdbc;}
    @GetMapping("/list") public Result<?> list(@RequestParam(required=false)String eventType,@RequestParam(required=false)String fromDate,
            @RequestParam(required=false)String toDate,@RequestParam(required=false)Integer page,@RequestParam(required=false)Integer size){
        var clauses=new ArrayList<String>();var args=new ArrayList<Object>();
        if(eventType!=null&&!eventType.isBlank()){clauses.add("e.event_type=?");args.add(eventType);}
        try {
            LocalDate from=fromDate==null||fromDate.isBlank()?null:LocalDate.parse(fromDate);
            LocalDate to=toDate==null||toDate.isBlank()?null:LocalDate.parse(toDate);
            if (from!=null && to!=null && from.isAfter(to)) throw new BizException(400,"开始日期不能晚于结束日期");
            if(from!=null){clauses.add("e.occurred_at>=?");args.add(Timestamp.valueOf(from.atStartOfDay()));}
            if(to!=null){clauses.add("e.occurred_at<?");args.add(Timestamp.valueOf(to.plusDays(1).atStartOfDay()));}
        } catch (java.time.DateTimeException ex) { throw new BizException(400,"请选择有效的开始日期和结束日期"); }
        var data=DbPaging.query(jdbc,"""
                SELECT e.event_id,e.actor_id,e.event_type,e.target_type,e.target_id,e.occurred_at,e.detail_json,
                       actor.username AS actor_username,actor.display_name AS actor_display_name,
                       target.username AS target_username,target.display_name AS target_display_name,
                       v.run_id,r.image_id,t.task_id,t.task_code,l.line_name,v.verdict,v.note_text,
                       (SELECT COUNT(*) FROM review_item x WHERE x.review_id=v.review_id AND x.decision='KEEP') AS keep_cnt,
                       (SELECT COUNT(*) FROM review_item x WHERE x.review_id=v.review_id AND x.decision='REJECT') AS reject_cnt,
                       (SELECT COUNT(*) FROM review_item x WHERE x.review_id=v.review_id AND x.decision='ADJUST') AS adjust_cnt,
                       (SELECT COUNT(*) FROM review_item x WHERE x.review_id=v.review_id AND x.decision='ADD') AS add_cnt
                FROM audit_event e
                LEFT JOIN app_user actor ON actor.user_id=e.actor_id
                LEFT JOIN app_user target ON e.target_type='USER' AND target.user_id=e.target_id
                LEFT JOIN image_review v ON e.target_type='IMAGE_REVIEW' AND v.review_id=e.target_id
                LEFT JOIN detection_run r ON r.run_id=v.run_id
                LEFT JOIN inspection_image i ON i.image_id=r.image_id
                LEFT JOIN inspection_task t ON (e.target_type='INSPECTION_TASK' AND t.task_id=e.target_id)
                                           OR (e.target_type='IMAGE_REVIEW' AND t.task_id=i.task_id)
                LEFT JOIN power_line l ON l.line_id=t.line_id
                """+(clauses.isEmpty()?"":" WHERE "+String.join(" AND ",clauses))+
                " ORDER BY e.occurred_at DESC,e.event_id DESC",args,page,size);
        return Result.ok(new PageResult<>(data.total(),data.page(),data.size(),
                data.list().stream().map(AuditDisplay::present).toList()));
    }
}

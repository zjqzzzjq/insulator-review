package com.insulator.audit;

import com.insulator.common.DbPaging;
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
        if(eventType!=null&&!eventType.isBlank()){clauses.add("event_type=?");args.add(eventType);}
        if(fromDate!=null&&!fromDate.isBlank()){clauses.add("occurred_at>=?");args.add(Timestamp.valueOf(LocalDate.parse(fromDate).atStartOfDay()));}
        if(toDate!=null&&!toDate.isBlank()){clauses.add("occurred_at<?");args.add(Timestamp.valueOf(LocalDate.parse(toDate).plusDays(1).atStartOfDay()));}
        return Result.ok(DbPaging.query(jdbc,"SELECT event_id,actor_id,event_type,target_type,target_id,occurred_at,detail_json FROM audit_event"+(clauses.isEmpty()?"":" WHERE "+String.join(" AND ",clauses))+" ORDER BY occurred_at DESC,event_id DESC",args,page,size));
    }
}

package com.insulator.review;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.insulator.common.BizException;
import com.insulator.common.Constants;
import com.insulator.common.DbPaging;
import com.insulator.common.Result;
import com.insulator.common.Rows;
import com.insulator.security.RequireRole;
import com.insulator.security.SessionUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController @RequestMapping("/api/review") @Validated
public class ReviewController {
    private final JdbcTemplate jdbc;private final ProcDao proc;private final ObjectMapper json;
    public ReviewController(JdbcTemplate jdbc,ProcDao proc,ObjectMapper json){this.jdbc=jdbc;this.proc=proc;this.json=json;}
    @GetMapping("/queue") @RequireRole({"REVIEWER","ADMIN"})
    public Result<?> queue(@RequestParam(required=false)Integer page,@RequestParam(required=false)Integer size){
        return Result.ok(DbPaging.query(jdbc,"SELECT q.run_id,q.image_id,q.task_id,q.line_id,l.line_name,q.captured_at,q.weather_code,q.quality_flag,q.candidate_cnt,i.thumb_key FROM v_review_queue q JOIN power_line l ON l.line_id=q.line_id JOIN inspection_image i ON i.image_id=q.image_id ORDER BY q.captured_at DESC,q.image_id DESC",List.of(),page,size));
    }
    @GetMapping("/{runId}") @RequireRole({"REVIEWER","ADMIN"})
    public Result<?> detail(@PathVariable long runId){
        var runs=jdbc.query("SELECT r.run_id,r.image_id,r.run_no,r.run_state,i.task_id,i.pixel_width,i.pixel_height,i.captured_at,i.weather_code,i.quality_flag,i.file_key,i.thumb_key,l.line_name FROM detection_run r JOIN inspection_image i ON i.image_id=r.image_id JOIN inspection_task t ON t.task_id=i.task_id JOIN power_line l ON l.line_id=t.line_id WHERE r.run_id=?",(rs,n)->Rows.map(rs),runId);
        if(runs.isEmpty())throw new BizException(404,"检测轮次不存在");
        Map<String,Object> run=runs.getFirst();
        var boxes=jdbc.query("SELECT box_id,class_code,score,x1,y1,x2,y2,est_shed_cnt FROM detection_box WHERE run_id=? ORDER BY box_id",(rs,n)->Rows.map(rs),runId);
        var reviews=jdbc.query("SELECT review_id,reviewer_id,verdict,note_text,submitted_at FROM image_review WHERE run_id=?",(rs,n)->Rows.map(rs),runId);
        boolean reviewed=!reviews.isEmpty();
        Map<String,Object> result=new java.util.LinkedHashMap<>();
        result.put("runId",runId);result.put("imageId",run.get("imageId"));result.put("taskId",run.get("taskId"));
        result.put("lineName",run.get("lineName"));result.put("imageWidth",run.get("pixelWidth"));result.put("imageHeight",run.get("pixelHeight"));
        result.put("capturedAt",run.get("capturedAt"));result.put("weatherCode",run.get("weatherCode"));result.put("qualityFlag",run.get("qualityFlag"));
        result.put("originUrl","/api/image/"+run.get("imageId")+"/origin");result.put("thumbUrl","/api/image/"+run.get("imageId")+"/thumb");
        result.put("boxes",boxes);result.put("reviewed",reviewed);
        if(reviewed){
            Map<String,Object> review=reviews.getFirst();
            var items=jdbc.query("SELECT box_id,decision,x1,y1,x2,y2,reason_code FROM review_item WHERE review_id=? ORDER BY item_id",(rs,n)->Rows.map(rs),review.get("reviewId"));
            result.put("review",Map.of("reviewId",review.get("reviewId"),"reviewerId",review.get("reviewerId"),"verdict",review.get("verdict"),"note",review.get("noteText")==null?"":review.get("noteText"),"submittedAt",review.get("submittedAt"),"items",items));
        }
        return Result.ok(result);
    }
    public record ReviewItem(Long boxId,@NotBlank String decision,Integer x1,Integer y1,Integer x2,Integer y2,String reasonCode){}
    public record Submit(@NotNull Long runId,@NotBlank String verdict,String note,List<@Valid ReviewItem> items){}
    @PostMapping("/submit") @RequireRole("REVIEWER") @Transactional
    public Result<Long> submit(@Valid @RequestBody Submit request,HttpServletRequest http){
        SessionUser user=(SessionUser)http.getSession(false).getAttribute(Constants.LOGIN_USER);
        try{
            String items=json.writeValueAsString(request.items()==null?List.of():request.items());
            long id=proc.submitReview(request.runId(),user.userId(),request.verdict().toUpperCase(java.util.Locale.ROOT),items,request.note()==null?"":request.note());
            return Result.ok(id);
        }catch(JsonProcessingException error){throw new BizException(400,"复核明细无法序列化");}
    }
}

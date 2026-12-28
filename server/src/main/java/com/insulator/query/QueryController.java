package com.insulator.query;

import com.insulator.common.DbPaging;
import com.insulator.common.PageResult;
import com.insulator.common.Result;
import com.insulator.common.Rows;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController @RequestMapping("/api/query")
public class QueryController {
    private final JdbcTemplate jdbc;
    public QueryController(JdbcTemplate jdbc){this.jdbc=jdbc;}
    @GetMapping("/list")
    public Result<PageResult<Map<String,Object>>> list(@RequestParam(required=false)Long lineId,@RequestParam(required=false)String startDate,
            @RequestParam(required=false)String endDate,@RequestParam(required=false)String reviewStatus,@RequestParam(required=false)String weather,
            @RequestParam(required=false)Integer page,@RequestParam(required=false)Integer size){
        var query=filters(lineId,startDate,endDate,reviewStatus,weather);
        return Result.ok(DbPaging.query(jdbc,"SELECT image_id,task_id,line_id,line_name,captured_at,weather_code,quality_flag,run_id,review_id,reviewer_id,review_status,verdict,note_text,submitted_at,keep_cnt,reject_cnt,adjust_cnt,add_cnt FROM v_review_result"+query.where()+" ORDER BY captured_at DESC,image_id DESC",query.args(),page,size));
    }
    @GetMapping(value="/export.csv",produces="text/csv;charset=UTF-8")
    public void export(@RequestParam(required=false)Long lineId,@RequestParam(required=false)String startDate,@RequestParam(required=false)String endDate,
            @RequestParam(required=false)String reviewStatus,@RequestParam(required=false)String weather,HttpServletResponse response)throws IOException{
        var query=filters(lineId,startDate,endDate,reviewStatus,weather);
        var rows=jdbc.query("SELECT image_id,task_id,line_id,line_name,captured_at,weather_code,quality_flag,review_status,verdict,note_text,keep_cnt,reject_cnt,adjust_cnt,add_cnt FROM v_review_result"+query.where()+" ORDER BY captured_at DESC,image_id DESC",(rs,n)->Rows.map(rs),query.args().toArray());
        response.setCharacterEncoding("UTF-8");response.setContentType("text/csv;charset=UTF-8");response.setHeader("Content-Disposition","attachment; filename=insulator-review.csv");
        var out=response.getOutputStream();out.write(new byte[]{(byte)0xEF,(byte)0xBB,(byte)0xBF});
        out.write("图片编号,任务编号,线路,拍摄时间,天气,图像质量,复核状态,复核结论,备注,保留框,驳回框,修正框,补录框\r\n".getBytes(StandardCharsets.UTF_8));
        for(Map<String,Object> row:rows){Object[] cells={row.get("imageId"),row.get("taskId"),row.get("lineName"),row.get("capturedAt"),row.get("weatherCode"),row.get("qualityFlag"),row.get("reviewStatus"),row.get("verdict"),row.get("noteText"),row.get("keepCnt"),row.get("rejectCnt"),row.get("adjustCnt"),row.get("addCnt")};
            String line=java.util.Arrays.stream(cells).map(QueryController::csv).collect(java.util.stream.Collectors.joining(","))+"\r\n";out.write(line.getBytes(StandardCharsets.UTF_8));}
    }
    private record Filters(String where,List<Object> args){}
    private static Filters filters(Long lineId,String from,String to,String status,String weather){
        var clauses=new ArrayList<String>();var args=new ArrayList<Object>();
        if(lineId!=null){clauses.add("line_id=?");args.add(lineId);}
        if(from!=null&&!from.isBlank()){clauses.add("captured_at>=?");args.add(Timestamp.valueOf(LocalDate.parse(from).atStartOfDay()));}
        if(to!=null&&!to.isBlank()){clauses.add("captured_at<?");args.add(Timestamp.valueOf(LocalDate.parse(to).plusDays(1).atStartOfDay()));}
        if(status!=null&&!status.isBlank()){String value=status.toUpperCase(java.util.Locale.ROOT);if(!java.util.Set.of("PENDING","PRESENT","ABSENT","UNREADABLE").contains(value))throw new IllegalArgumentException("invalid review status");clauses.add("review_status=?");args.add(value);}
        if(weather!=null&&!weather.isBlank()){String value=weather.toUpperCase(java.util.Locale.ROOT);if(!java.util.Set.of("CLEAR","CLOUDY","FOG","RAIN","SNOW","UNKNOWN").contains(value))throw new IllegalArgumentException("invalid weather");clauses.add("weather_code=?");args.add(value);}
        return new Filters(clauses.isEmpty()?"":" WHERE "+String.join(" AND ",clauses),List.copyOf(args));
    }
    private static String csv(Object value){String text=value==null?"":String.valueOf(value).replace("\r\n","\n").replace('\r','\n');return text.matches("(?s).*[\",\n].*")?'"'+text.replace("\"","\"\"")+'"':text;}
}

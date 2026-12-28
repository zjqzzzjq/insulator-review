package com.insulator.model;

import com.insulator.common.BizException;
import com.insulator.common.JdbcIds;
import com.insulator.common.Result;
import com.insulator.common.Rows;
import com.insulator.security.RequireRole;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController @RequestMapping("/api/model")
public class ModelController {
    private final JdbcTemplate jdbc;
    public ModelController(JdbcTemplate jdbc){this.jdbc=jdbc;}
    @GetMapping("/list") public Result<?> list(){return Result.ok(jdbc.query("SELECT model_id,model_code,model_version,model_kind,input_size,weight_sha256,map50,is_active,registered_at FROM model_version ORDER BY registered_at DESC,model_id DESC",(rs,n)->Rows.map(rs)));}
    @PostMapping("/save") @RequireRole("ADMIN")
    public Result<Long> save(@RequestBody Map<String,Object>b){
        String code=text(b,"modelCode"),version=text(b,"modelVersion"),kind=text(b,"modelKind","DET").toUpperCase(java.util.Locale.ROOT);
        String sha=text(b,"weightSha256").toLowerCase(java.util.Locale.ROOT);
        if(code.isBlank()||version.isBlank())throw new BizException(400,"请填写模型编号和版本");
        if(!kind.equals("DET"))throw new BizException(400,"模型类型必须为 DET");
        if(!sha.matches("[0-9a-f]{64}"))throw new BizException(400,"模型必须提供实际权重 SHA-256");
        int size=integer(b.get("inputSize"));if(size<32||size>4096)throw new BizException(400,"模型输入尺寸超出范围");
        Double map50=b.get("map50")==null?null:decimal(b.get("map50"));if(map50!=null&&(map50<0||map50>1))throw new BizException(400,"map50 必须在 0 到 1 之间");
        Object id=b.get("modelId");if(id==null||String.valueOf(id).isBlank())return Result.ok(JdbcIds.insert(jdbc,"INSERT INTO model_version(model_code,model_version,model_kind,input_size,weight_sha256,map50,is_active,registered_at) VALUES(?,?,?,?,?,?,?,SYSTIMESTAMP)","MODEL_ID",code,version,kind,size,sha,map50,text(b,"isActive","N").toUpperCase(java.util.Locale.ROOT)));
        long modelId=Long.parseLong(String.valueOf(id));jdbc.update("UPDATE model_version SET model_code=?,model_version=?,model_kind=?,input_size=?,weight_sha256=?,map50=? WHERE model_id=?",code,version,kind,size,sha,map50,modelId);return Result.ok(modelId);
    }
    @PostMapping("/toggle") @RequireRole("ADMIN") @Transactional
    public Result<Void> toggle(@RequestBody Map<String,Object>b){
        long id=Long.parseLong(String.valueOf(b.get("modelId")));String active=text(b,"isActive","N").toUpperCase(java.util.Locale.ROOT);
        if(!List.of("Y","N").contains(active))throw new BizException(400,"启用标记必须为 Y 或 N");
        jdbc.query("SELECT model_id FROM model_version FOR UPDATE",(rs,n)->rs.getLong(1));
        if(active.equals("Y"))jdbc.update("UPDATE model_version SET is_active='N' WHERE is_active='Y'");
        if(jdbc.update("UPDATE model_version SET is_active=? WHERE model_id=?",active,id)!=1)throw new BizException(404,"模型版本不存在");
        return Result.ok();
    }
    private static String text(Map<String,Object>b,String key){return text(b,key,"");}
    private static String text(Map<String,Object>b,String key,String fallback){Object value=b.get(key);return value==null?fallback:String.valueOf(value).trim();}
    private static int integer(Object value){try{return Integer.parseInt(String.valueOf(value));}catch(Exception ex){throw new BizException(400,"输入尺寸不合法");}}
    private static double decimal(Object value){try{return Double.parseDouble(String.valueOf(value));}catch(Exception ex){throw new BizException(400,"map50 不合法");}}
}

package com.insulator.user;

import com.insulator.common.BizException;
import com.insulator.common.DbPaging;
import com.insulator.common.JdbcIds;
import com.insulator.common.Result;
import com.insulator.security.PasswordUtil;
import com.insulator.security.RequireRole;
import java.util.ArrayList;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController @RequestMapping("/api/user") @RequireRole("ADMIN")
public class UserController {
    private final JdbcTemplate jdbc;
    public UserController(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    @GetMapping("/list")
    public Result<?> list(@RequestParam(required=false) Integer page, @RequestParam(required=false) Integer size,
                          @RequestParam(required=false) String keyword) {
        var args = new ArrayList<Object>(); String where = "";
        if (keyword != null && !keyword.isBlank()) { where=" WHERE LOWER(username) LIKE ? OR LOWER(display_name) LIKE ?";
            String key="%"+keyword.trim().toLowerCase(java.util.Locale.ROOT)+"%"; args.add(key); args.add(key); }
        return Result.ok(DbPaging.query(jdbc,"SELECT user_id,username,display_name,role_code,status,TO_CHAR(created_at,'YYYY-MM-DD HH24:MI:SS') AS created_at,TO_CHAR(last_login_at,'YYYY-MM-DD HH24:MI:SS') AS last_login_at FROM app_user"+where+" ORDER BY username",args,page,size));
    }
    @PostMapping("/save")
    public Result<Long> save(@RequestBody Map<String,Object> body) {
        String username=required(body,"username").trim(); String display=required(body,"displayName").trim();
        String role=required(body,"roleCode").toUpperCase(java.util.Locale.ROOT); String status=text(body,"status","ACTIVE").toUpperCase(java.util.Locale.ROOT);
        if(!java.util.Set.of("ADMIN","INSPECTOR","REVIEWER").contains(role)||!java.util.Set.of("ACTIVE","DISABLED","LOCKED").contains(status)) throw new BizException(400,"用户角色或状态不合法");
        Object userId=body.get("userId"); String password=text(body,"password","");
        if(userId==null||String.valueOf(userId).isBlank()) {
            if(password.isBlank()) throw new BizException(400,"新用户必须设置密码");
            if(password.codePointCount(0,password.length())<8) throw new BizException(400,"密码至少需要 8 位");
            long id=JdbcIds.insert(jdbc,"INSERT INTO app_user(username,password_hash,display_name,role_code,status,created_at) VALUES(?,?,?,?,?,SYSTIMESTAMP)","USER_ID",username,PasswordUtil.hash(password),display,role,status);
            return Result.ok(id);
        }
        long id=number(userId);
        var existing=jdbc.query("SELECT status FROM app_user WHERE user_id=?",(rs,row)->rs.getString(1),id);
        if(existing.isEmpty()) throw new BizException(404,"用户不存在");
        if("WITHDRAWN".equalsIgnoreCase(existing.getFirst())) throw new BizException(409,"已注销账号不能恢复或修改");
        if(password.isBlank()) jdbc.update("UPDATE app_user SET username=?,display_name=?,role_code=?,status=? WHERE user_id=?",username,display,role,status,id);
        else {if(password.codePointCount(0,password.length())<8) throw new BizException(400,"密码至少需要 8 位");jdbc.update("UPDATE app_user SET username=?,password_hash=?,display_name=?,role_code=?,status=? WHERE user_id=?",username,PasswordUtil.hash(password),display,role,status,id);}
        return Result.ok(id);
    }
    @PostMapping("/toggle")
    public Result<Void> toggle(@RequestBody Map<String,Object> body) {
        String status=text(body,"status","").toUpperCase(java.util.Locale.ROOT);
        if(!java.util.Set.of("ACTIVE","DISABLED","LOCKED").contains(status)) throw new BizException(400,"用户状态不合法");
        long id=number(body.get("userId"));
        if(jdbc.update("UPDATE app_user SET status=? WHERE user_id=? AND status<>'WITHDRAWN'",status,id)!=1) {
            var existing=jdbc.query("SELECT status FROM app_user WHERE user_id=?",(rs,row)->rs.getString(1),id);
            if(!existing.isEmpty()&&"WITHDRAWN".equalsIgnoreCase(existing.getFirst())) throw new BizException(409,"已注销账号不能恢复");
            throw new BizException(404,"用户不存在");
        }
        return Result.ok();
    }
    private static String text(Map<String,Object> b,String k,String d){Object v=b.get(k);return v==null?d:String.valueOf(v);}
    private static String required(Map<String,Object>b,String k){String v=text(b,k,"");if(v.isBlank())throw new BizException(400,"请填写"+k);return v;}
    private static long number(Object v){try{return Long.parseLong(String.valueOf(v));}catch(Exception e){throw new BizException(400,"用户 ID 不合法");}}
}

package com.insulator.user;

import com.insulator.audit.AccountAuditDetails;
import com.insulator.common.BizException;
import com.insulator.common.Constants;
import com.insulator.common.DbPaging;
import com.insulator.common.JdbcIds;
import com.insulator.common.Result;
import com.insulator.security.PasswordUtil;
import com.insulator.security.RequireRole;
import com.insulator.security.SessionUser;
import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.SessionAttribute;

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
    @PostMapping("/save") @Transactional
    public Result<Long> save(@RequestBody Map<String,Object> body,
                             @SessionAttribute(Constants.LOGIN_USER) SessionUser actor) {
        String username=required(body,"username").trim(); String display=required(body,"displayName").trim();
        String role=required(body,"roleCode").toUpperCase(java.util.Locale.ROOT); String status=text(body,"status","ACTIVE").toUpperCase(java.util.Locale.ROOT);
        if(!java.util.Set.of("ADMIN","INSPECTOR","REVIEWER").contains(role)||!java.util.Set.of("ACTIVE","DISABLED","LOCKED").contains(status)) throw new BizException(400,"用户角色或状态不合法");
        if ("ADMIN".equals(role) && !"ACTIVE".equals(status)) throw new BizException(403,"管理员账户不能停用或锁定");
        Object userId=body.get("userId"); String password=text(body,"password","");
        if(userId==null||String.valueOf(userId).isBlank()) {
            if(password.isBlank()) throw new BizException(400,"新用户必须设置密码");
            if(password.codePointCount(0,password.length())<8) throw new BizException(400,"密码至少需要 8 位");
            long id=JdbcIds.insert(jdbc,"INSERT INTO app_user(username,password_hash,display_name,role_code,status,created_at) VALUES(?,?,?,?,?,SYSTIMESTAMP)","USER_ID",username,PasswordUtil.hash(password),display,role,status);
            return Result.ok(id);
        }
        long id=number(userId);
        if(!password.isBlank()) throw new BizException(400,"请通过重置密码功能修改用户密码");
        checkChange(actor,id,status,role);
        jdbc.update("UPDATE app_user SET username=?,display_name=?,role_code=?,status=? WHERE user_id=?",username,display,role,status,id);
        return Result.ok(id);
    }

    @PostMapping("/reset-password") @Transactional
    public Result<Void> resetPassword(@RequestBody Map<String,Object> body,
                                      @SessionAttribute(Constants.LOGIN_USER) SessionUser actor) {
        long id=number(body.get("userId"));
        if (!Constants.ADMIN.equals(actor.roleCode()) || actor.userId()==id)
            throw new BizException(403,"仅管理员可重置其他普通用户的密码");
        if (!(body.get("newPassword") instanceof String password) || password.isBlank()
                || password.codePointCount(0,password.length())<8)
            throw new BizException(400,"新密码至少需要 8 位，不能全为空格");
        var user=lockAccount(id);
        if (!Constants.INSPECTOR.equals(user.get("ROLE_CODE")) && !Constants.REVIEWER.equals(user.get("ROLE_CODE")))
            throw new BizException(403,"只能重置巡检员和复核员的密码");
        int changed=jdbc.update("UPDATE app_user SET password_hash=? WHERE user_id=?",PasswordUtil.hash(password),id);
        if (changed!=1) throw new BizException(409,"账号状态已变更，请刷新列表");
        jdbc.update("INSERT INTO audit_event(event_id,actor_id,event_type,target_type,target_id,occurred_at,detail_json) "+
                "VALUES(audit_seq.NEXTVAL,?,'USER_PASSWORD_RESET','USER',?,SYSTIMESTAMP,?)",actor.userId(),id,
                AccountAuditDetails.snapshot(actor,user,String.valueOf(user.get("STATUS"))));
        return Result.ok();
    }
    @PostMapping("/toggle") @Transactional
    public Result<Void> toggle(@RequestBody Map<String,Object> body,
                               @SessionAttribute(Constants.LOGIN_USER) SessionUser actor) {
        String status=text(body,"status","").toUpperCase(java.util.Locale.ROOT);
        if(!java.util.Set.of("ACTIVE","DISABLED","LOCKED").contains(status)) throw new BizException(400,"用户状态不合法");
        long id=number(body.get("userId"));
        checkChange(actor,id,status,null);
        jdbc.update("UPDATE app_user SET status=? WHERE user_id=?",status,id);
        return Result.ok();
    }

    @PostMapping("/withdraw") @Transactional
    public Result<Void> withdraw(@RequestBody Map<String,Object> body,
                                 @SessionAttribute(Constants.LOGIN_USER) SessionUser actor) {
        long id=number(body.get("userId"));
        var user=checkChange(actor,id,"WITHDRAWN",null);
        // Administrator withdrawal revokes access while preserving inspection and audit records.
        int changed=jdbc.update("UPDATE app_user SET status='WITHDRAWN',password_hash=? WHERE user_id=?",
                PasswordUtil.hash(UUID.randomUUID().toString()),id);
        if (changed!=1) throw new BizException(409,"账户状态已变更，请刷新列表");
        jdbc.update("INSERT INTO audit_event(event_id,actor_id,event_type,target_type,target_id,occurred_at,detail_json) "+
                "VALUES(audit_seq.NEXTVAL,?,'USER_WITHDRAW','USER',?,SYSTIMESTAMP,?)",actor.userId(),id,
                AccountAuditDetails.snapshot(actor,user,"WITHDRAWN"));
        return Result.ok();
    }

    private Map<String,Object> lockAccount(long id) {
        var rows=jdbc.queryForList("SELECT username,display_name,role_code,status FROM app_user WHERE user_id=? FOR UPDATE",id);
        if (rows.isEmpty()) throw new BizException(404,"用户不存在");
        var user=rows.getFirst();
        if ("WITHDRAWN".equals(user.get("STATUS"))) throw new BizException(409,"已注销账户不能恢复或修改");
        return user;
    }

    private Map<String,Object> checkChange(SessionUser actor,long id,String nextStatus,String nextRole) {
        if (id==actor.userId() && !"ACTIVE".equals(nextStatus))
            throw new BizException(403,"不能停用、锁定或注销自己的账户");
        var user=lockAccount(id);
        if ("ADMIN".equals(user.get("ROLE_CODE"))) {
            if (!"ACTIVE".equals(nextStatus)) throw new BizException(403,"管理员账户不能停用、锁定或注销");
            if (nextRole!=null && !"ADMIN".equals(nextRole)) throw new BizException(403,"不能移除管理员角色");
        }
        return user;
    }
    private static String text(Map<String,Object> b,String k,String d){Object v=b.get(k);return v==null?d:String.valueOf(v);}
    private static String required(Map<String,Object>b,String k){String v=text(b,k,"");if(v.isBlank())throw new BizException(400,"请填写"+k);return v;}
    private static long number(Object v){try{return Long.parseLong(String.valueOf(v));}catch(Exception e){throw new BizException(400,"用户 ID 不合法");}}
}

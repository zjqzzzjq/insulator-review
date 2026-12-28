package com.insulator.security;

import com.insulator.common.BizException;
import com.insulator.common.Constants;
import com.insulator.common.JdbcIds;
import com.insulator.common.Result;
import com.insulator.common.Rows;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.NotBlank;
import java.util.Map;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
@Validated
public class AuthController {
    private final JdbcTemplate jdbc;
    private final AccountWithdrawalService accountWithdrawalService;
    public AuthController(JdbcTemplate jdbc, AccountWithdrawalService accountWithdrawalService) { this.jdbc = jdbc; this.accountWithdrawalService = accountWithdrawalService; }
    public record LoginRequest(@NotBlank String username, @NotBlank String password) {}
    public record RegisterRequest(@NotBlank String username, @NotBlank String displayName,
                                  @NotBlank String password) {}

    @PostMapping("/register")
    public Result<Map<String,Object>> register(@RequestBody RegisterRequest body) {
        String username=body.username().trim();
        String displayName=body.displayName().trim();
        String password=body.password();
        if(!username.matches("[A-Za-z0-9][A-Za-z0-9_.-]{2,31}"))
            throw new BizException(400,"账号需为 3–32 位字母、数字、点、下划线或连字符");
        if(displayName.isBlank()||displayName.length()>64)
            throw new BizException(400,"姓名需填写且不能超过 64 个字符");
        if(password.codePointCount(0,password.length())<8)
            throw new BizException(400,"密码至少需要 8 位");
        try {
            long id=JdbcIds.insert(jdbc,
                    "INSERT INTO app_user(username,password_hash,display_name,role_code,status,created_at) VALUES(?,?,?,?, 'ACTIVE',SYSTIMESTAMP)",
                    "USER_ID",username,PasswordUtil.hash(password),displayName,"INSPECTOR");
            return Result.ok(Map.of("userId",id,"username",username,"displayName",displayName,"roleCode","INSPECTOR"));
        } catch(DuplicateKeyException duplicate) {
            throw new BizException(409,"这个账号名已经注册，请换一个");
        }
    }

    @PostMapping("/login")
    public Result<SessionUser> login(@RequestBody LoginRequest body, HttpServletRequest request) {
        var users = jdbc.query("SELECT user_id, username, password_hash, display_name, role_code, status FROM app_user WHERE username = ?",
                (rs, row) -> Rows.map(rs), body.username().trim());
        if (users.isEmpty()) throw new BizException(404, "账号尚未注册，请先注册");
        Map<String, Object> user = users.getFirst();
        if ("DISABLED".equalsIgnoreCase(String.valueOf(user.get("status")))) throw new BizException(401, "账号已停用");
        if ("LOCKED".equalsIgnoreCase(String.valueOf(user.get("status")))) throw new BizException(401, "账号已锁定");
        if (!"ACTIVE".equalsIgnoreCase(String.valueOf(user.get("status")))) throw new BizException(401, "账号当前不可登录");
        if (!PasswordUtil.matches(body.password(), String.valueOf(user.get("passwordHash")))) throw new BizException(401, "密码错误");
        SessionUser principal = new SessionUser(((Number) user.get("userId")).longValue(),
                String.valueOf(user.get("username")), String.valueOf(user.get("displayName")),
                String.valueOf(user.get("roleCode")));
        var session = request.getSession(true);
        request.changeSessionId();
        session.setAttribute(Constants.LOGIN_USER, principal);
        jdbc.update("UPDATE app_user SET last_login_at = SYSTIMESTAMP WHERE user_id = ?", principal.userId());
        return Result.ok(principal);
    }
    @GetMapping("/me")
    public Result<SessionUser> me(HttpServletRequest request) {
        return Result.ok((SessionUser) request.getSession(false).getAttribute(Constants.LOGIN_USER));
    }
    @GetMapping("/profile")
    public Result<Map<String,Object>> profile(HttpServletRequest request) {
        SessionUser current=(SessionUser)request.getSession(false).getAttribute(Constants.LOGIN_USER);
        var rows=jdbc.query("SELECT user_id,username,display_name,role_code,status,TO_CHAR(created_at,'YYYY-MM-DD HH24:MI:SS') AS created_at,TO_CHAR(last_login_at,'YYYY-MM-DD HH24:MI:SS') AS last_login_at FROM app_user WHERE user_id=?",
                (rs,row)->Rows.map(rs),current.userId());
        if(rows.isEmpty())throw new BizException(404,"账号不存在");
        Map<String,Object> user=rows.getFirst();
        Integer taskCount=jdbc.queryForObject("SELECT COUNT(*) FROM inspection_task WHERE owner_id=?",Integer.class,current.userId());
        Integer imageCount=jdbc.queryForObject("SELECT COUNT(*) FROM inspection_image i JOIN inspection_task t ON t.task_id=i.task_id WHERE t.owner_id=?",Integer.class,current.userId());
        Integer activityCount=jdbc.queryForObject("SELECT COUNT(*) FROM audit_event WHERE actor_id=?",Integer.class,current.userId());
        var recent=jdbc.query("SELECT event_type,target_type,target_id,TO_CHAR(occurred_at,'YYYY-MM-DD HH24:MI:SS') AS occurred_at FROM audit_event WHERE actor_id=? ORDER BY occurred_at DESC FETCH FIRST 5 ROWS ONLY",
                (rs,row)->Rows.map(rs),current.userId());
        return Result.ok(Map.of("user",user,"stats",Map.of("taskCount",taskCount==null?0:taskCount,"imageCount",imageCount==null?0:imageCount,"activityCount",activityCount==null?0:activityCount),"recentActivity",recent));
    }
    public record ProfileUpdate(String displayName,String currentPassword,String newPassword) {}
    @PostMapping("/profile")
    public Result<SessionUser> updateProfile(@RequestBody ProfileUpdate body,HttpServletRequest request) {
        SessionUser current=(SessionUser)request.getSession(false).getAttribute(Constants.LOGIN_USER);
        if(body.displayName()==null||body.displayName().isBlank()||body.displayName().trim().length()>64)
            throw new BizException(400,"姓名需填写且不能超过 64 个字符");
        var rows=jdbc.query("SELECT password_hash FROM app_user WHERE user_id=? AND status='ACTIVE'",
                (rs,row)->rs.getString(1),current.userId());
        if(rows.isEmpty())throw new BizException(401,"账号当前不可用，请重新登录");
        String next=body.newPassword()==null?"":body.newPassword();
        if(!next.isEmpty()&&(body.currentPassword()==null||!PasswordUtil.matches(body.currentPassword(),rows.getFirst())))
            throw new BizException(401,"当前密码错误");
        if(!next.isEmpty()&&next.codePointCount(0,next.length())<8)throw new BizException(400,"新密码至少需要 8 位");
        if(next.isEmpty())jdbc.update("UPDATE app_user SET display_name=? WHERE user_id=?",body.displayName().trim(),current.userId());
        else jdbc.update("UPDATE app_user SET display_name=?,password_hash=? WHERE user_id=?",body.displayName().trim(),PasswordUtil.hash(next),current.userId());
        SessionUser updated=new SessionUser(current.userId(),current.username(),body.displayName().trim(),current.roleCode());
        request.getSession(false).setAttribute(Constants.LOGIN_USER,updated);
        return Result.ok(updated);
    }
    @PostMapping("/logout")
    public Result<Void> logout(HttpServletRequest request) {
        if (request.getSession(false) != null) request.getSession(false).invalidate();
        return Result.ok();
    }
    @PostMapping("/withdraw")
    public Result<Void> withdraw(@RequestBody Map<String,String> body,HttpServletRequest request) {
        SessionUser current=(SessionUser)request.getSession(false).getAttribute(Constants.LOGIN_USER);
        accountWithdrawalService.withdraw(current,body.get("password"));
        request.getSession(false).invalidate();
        return Result.ok();
    }
}

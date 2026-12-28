package com.insulator.security;

import com.insulator.common.BizException;
import com.insulator.common.FileStore;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class AccountWithdrawalService {
    private static final Logger log = LoggerFactory.getLogger(AccountWithdrawalService.class);
    private final JdbcTemplate jdbc;
    private final FileStore files;
    private final TransactionTemplate transactions;

    public AccountWithdrawalService(JdbcTemplate jdbc, FileStore files,
                                    org.springframework.transaction.PlatformTransactionManager manager) {
        this.jdbc = jdbc;
        this.files = files;
        this.transactions = new TransactionTemplate(manager);
    }

    public void withdraw(SessionUser current, String password) {
        if (password == null || password.isBlank()) throw new BizException(400, "请输入当前密码确认注销");
        List<Long> taskIds = transactions.execute(status -> {
            var users = jdbc.query("SELECT password_hash,role_code,status FROM app_user WHERE user_id=? FOR UPDATE",
                    (rs, row) -> new UserState(rs.getString(1), rs.getString(2), rs.getString(3)), current.userId());
            if (users.isEmpty()) throw new BizException(404, "账号不存在");
            UserState user = users.getFirst();
            if (!"ACTIVE".equalsIgnoreCase(user.status())) throw new BizException(400, "当前账号不可注销");
            if (!PasswordUtil.matches(password, user.passwordHash())) throw new BizException(401, "当前密码错误");
            if ("ADMIN".equalsIgnoreCase(user.roleCode())) {
                Integer activeAdmins = jdbc.queryForObject("SELECT COUNT(*) FROM app_user WHERE role_code='ADMIN' AND status='ACTIVE'", Integer.class);
                if (activeAdmins != null && activeAdmins <= 1) throw new BizException(409, "系统至少需要保留一个启用的管理员账号");
            }

            List<Long> ownedTaskIds = jdbc.query("SELECT task_id FROM inspection_task WHERE owner_id=?",
                    (rs, row) -> rs.getLong(1), current.userId());
            jdbc.update("DELETE FROM review_item WHERE review_id IN (SELECT review_id FROM image_review WHERE reviewer_id=?) OR review_id IN (SELECT rv.review_id FROM image_review rv JOIN detection_run dr ON dr.run_id=rv.run_id JOIN inspection_image im ON im.image_id=dr.image_id JOIN inspection_task t ON t.task_id=im.task_id WHERE t.owner_id=?) OR box_id IN (SELECT b.box_id FROM detection_box b JOIN detection_run dr ON dr.run_id=b.run_id JOIN inspection_image im ON im.image_id=dr.image_id JOIN inspection_task t ON t.task_id=im.task_id WHERE t.owner_id=?)",
                    current.userId(), current.userId(), current.userId());
            jdbc.update("DELETE FROM image_review WHERE reviewer_id=? OR run_id IN (SELECT dr.run_id FROM detection_run dr JOIN inspection_image im ON im.image_id=dr.image_id JOIN inspection_task t ON t.task_id=im.task_id WHERE t.owner_id=?)",
                    current.userId(), current.userId());
            jdbc.update("UPDATE detection_box SET parent_box_id=NULL WHERE run_id IN (SELECT dr.run_id FROM detection_run dr JOIN inspection_image im ON im.image_id=dr.image_id JOIN inspection_task t ON t.task_id=im.task_id WHERE t.owner_id=?)", current.userId());
            jdbc.update("DELETE FROM detection_box WHERE run_id IN (SELECT dr.run_id FROM detection_run dr JOIN inspection_image im ON im.image_id=dr.image_id JOIN inspection_task t ON t.task_id=im.task_id WHERE t.owner_id=?)", current.userId());
            jdbc.update("DELETE FROM detection_run WHERE image_id IN (SELECT im.image_id FROM inspection_image im JOIN inspection_task t ON t.task_id=im.task_id WHERE t.owner_id=?)", current.userId());
            jdbc.update("DELETE FROM inspection_image WHERE task_id IN (SELECT task_id FROM inspection_task WHERE owner_id=?)", current.userId());
            jdbc.update("DELETE FROM inspection_task WHERE owner_id=?", current.userId());
            jdbc.update("DELETE FROM audit_event WHERE actor_id=? OR (target_type='USER' AND target_id=?)", current.userId(), current.userId());
            jdbc.update("UPDATE app_user SET status='WITHDRAWN',password_hash=?,last_login_at=NULL WHERE user_id=?",
                    PasswordUtil.hash(UUID.randomUUID().toString()), current.userId());
            return ownedTaskIds;
        });

        if (taskIds != null) for (Long taskId : taskIds) {
            try { files.deleteTaskFiles(taskId); }
            catch (IOException error) { log.error("Could not remove files for withdrawn user's task {} under {}", taskId, files.absoluteRoot(), error); }
        }
    }

    private record UserState(String passwordHash, String roleCode, String status) {}
}

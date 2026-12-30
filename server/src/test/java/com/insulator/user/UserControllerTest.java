package com.insulator.user;

import com.insulator.common.BizException;
import com.insulator.common.FileStore;
import com.insulator.security.AccountWithdrawalService;
import com.insulator.security.PasswordUtil;
import com.insulator.security.SessionUser;
import org.mockito.ArgumentCaptor;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class UserControllerTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final UserController users = new UserController(jdbc);
    private final SessionUser admin = new SessionUser(1, "admin", "Admin", "ADMIN");

    private void target(String role, String status) {
        when(jdbc.queryForList(anyString(), eq(2L)))
                .thenReturn(List.of(Map.of("ROLE_CODE", role, "STATUS", status,
                        "USERNAME","worker","DISPLAY_NAME","张三")));
    }

    @Test void cannotDisableOrWithdrawSelf() {
        assertThrows(BizException.class, () -> users.toggle(Map.of("userId", 1, "status", "DISABLED"), admin));
        assertThrows(BizException.class, () -> users.withdraw(Map.of("userId", 1), admin));
        assertThrows(BizException.class, () -> users.save(Map.of("userId", 1, "username", "admin",
                "displayName", "Admin", "roleCode", "ADMIN", "status", "LOCKED"), admin));
        verifyNoInteractions(jdbc);
    }

    @Test void personalCenterCannotWithdrawAnAdministrator() {
        var transactions = mock(PlatformTransactionManager.class);
        var service = new AccountWithdrawalService(jdbc, mock(FileStore.class), transactions);
        var error = assertThrows(BizException.class, () -> service.withdraw(admin, null));
        assertEquals(403, error.getCode());
        verifyNoInteractions(jdbc, transactions);
    }

    @Test void adminProtectionUsesStoredRole() {
        target("ADMIN", "ACTIVE");
        assertThrows(BizException.class, () -> users.toggle(Map.of("userId", 2, "status", "DISABLED"), admin));
        assertThrows(BizException.class, () -> users.withdraw(Map.of("userId", 2, "roleCode", "REVIEWER"), admin));
        assertThrows(BizException.class, () -> users.save(Map.of("userId", 2, "username", "other",
                "displayName", "Other", "roleCode", "INSPECTOR", "status", "DISABLED"), admin));
    }

    @Test void withdrawnAccountCannotBeReenabledOrWithdrawnAgain() {
        target("REVIEWER", "WITHDRAWN");
        assertThrows(BizException.class, () -> users.toggle(Map.of("userId", 2, "status", "ACTIVE"), admin));
        assertThrows(BizException.class, () -> users.withdraw(Map.of("userId", 2), admin));
    }

    @Test void administratorCanWithdrawDisabledInspectorAndActionIsAudited() {
        target("INSPECTOR", "DISABLED");
        when(jdbc.update(startsWith("UPDATE app_user SET status='WITHDRAWN'"), anyString(), eq(2L))).thenReturn(1);
        assertEquals(0, users.withdraw(Map.of("userId", 2), admin).code());
        var detail=ArgumentCaptor.forClass(String.class);
        verify(jdbc).update(startsWith("INSERT INTO audit_event"), eq(1L), eq(2L),detail.capture());
        assertTrue(detail.getValue().contains("张三"));
        assertTrue(detail.getValue().contains("DISABLED"));
        assertTrue(detail.getValue().contains("WITHDRAWN"));
    }

    @Test void resetOnlyUpdatesPasswordAndRecordsWhoDidIt() {
        target("INSPECTOR", "DISABLED");
        when(jdbc.update(startsWith("UPDATE app_user SET password_hash="), anyString(), eq(2L))).thenReturn(1);
        var reset = users.resetPassword(Map.of("userId", 2, "newPassword", "sample pass 123"), admin);
        assertNull(reset.data());
        var saved = ArgumentCaptor.forClass(String.class);
        verify(jdbc).update(eq("UPDATE app_user SET password_hash=? WHERE user_id=?"), saved.capture(), eq(2L));
        assertTrue(PasswordUtil.matches("sample pass 123", saved.getValue()));
        var detail=ArgumentCaptor.forClass(String.class);
        verify(jdbc).update(contains("USER_PASSWORD_RESET"), eq(1L), eq(2L),detail.capture());
        assertTrue(detail.getValue().contains("worker"));
        assertTrue(detail.getValue().contains("admin"));
        assertFalse(detail.getValue().contains("sample pass 123"));
        assertFalse(detail.getValue().contains(saved.getValue()));
    }

    @Test void resetRejectsInvalidInputAndUnauthorizedActors() {
        var inspector = new SessionUser(3, "tester", "Tester", "INSPECTOR");
        Map<String,Object> request = Map.of("userId", 2, "newPassword", "valid password");
        assertThrows(BizException.class, () -> users.resetPassword(request, inspector));
        assertThrows(BizException.class, () -> users.resetPassword(Map.of("userId", 1, "newPassword", "valid password"), admin));
        for (String value : List.of("", "        ", "1234567")) {
            assertThrows(BizException.class, () -> users.resetPassword(Map.of("userId", 2, "newPassword", value), admin));
        }
        verifyNoInteractions(jdbc);
    }

    @Test void resetChecksStoredRoleAndWithdrawalState() {
        Map<String,Object> request = Map.of("userId", 2, "newPassword", "valid password", "roleCode", "INSPECTOR");
        target("ADMIN", "ACTIVE");
        assertEquals(403, assertThrows(BizException.class, () -> users.resetPassword(request, admin)).getCode());
        target("REVIEWER", "WITHDRAWN");
        assertEquals(409, assertThrows(BizException.class, () -> users.resetPassword(request, admin)).getCode());
        verify(jdbc, never()).update(anyString(), anyString(), anyLong());
    }

    @Test void accountEditsCannotBypassResetRestrictions() {
        target("ADMIN", "ACTIVE");
        assertThrows(BizException.class, () -> users.save(Map.of("userId", 2, "username", "other",
                "displayName", "Other", "roleCode", "ADMIN", "password", "valid password"), admin));
    }
}

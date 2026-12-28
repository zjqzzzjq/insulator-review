package com.insulator.security;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PasswordUtilTest {
    @Test void hashesEightCharacterAndLongPasswords() {
        String eight = PasswordUtil.hash("12345678");
        String longPassword = PasswordUtil.hash("长密码".repeat(40));
        assertTrue(PasswordUtil.matches("12345678", eight));
        assertTrue(PasswordUtil.matches("长密码".repeat(40), longPassword));
        assertFalse(PasswordUtil.matches("12345679", eight));
    }

    @Test void keepsExistingBcryptCredentialsUsable() {
        String legacy = "$2b$12$06bvABBuN6PcKrhWAqH5CeLryr1.0FKsNC.Uwq1jNjax40Mmf5WEu";
        assertTrue(PasswordUtil.matches("Admin@123456", legacy));
    }
}

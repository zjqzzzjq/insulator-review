package com.insulator.security;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
public class JdbcAccountStatusLookup implements AccountStatusLookup {
    private final JdbcTemplate jdbc;
    public JdbcAccountStatusLookup(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    @Override public boolean isActive(long userId) {
        List<String> statuses=jdbc.query("SELECT status FROM app_user WHERE user_id=?",(rs,row)->rs.getString(1),userId);
        return !statuses.isEmpty() && "ACTIVE".equalsIgnoreCase(statuses.getFirst());
    }
}

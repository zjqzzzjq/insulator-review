package com.insulator.integration;

import java.sql.Clob;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.springframework.boot.autoconfigure.jdbc.JdbcProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.PropertySource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

@Configuration(proxyBeanMethods = false)
@PropertySource("classpath:oracle-api.properties")
@EnableConfigurationProperties(JdbcProperties.class)
public class OracleApiConfiguration {
    @Bean
    JdbcTemplate jdbcTemplate(DataSource dataSource, JdbcProperties properties) {
        JdbcTemplate jdbc = new AuditDetailJdbcTemplate(dataSource);
        JdbcProperties.Template settings = properties.getTemplate();
        jdbc.setFetchSize(settings.getFetchSize());
        jdbc.setMaxRows(settings.getMaxRows());
        if (settings.getQueryTimeout() != null) {
            jdbc.setQueryTimeout(Math.toIntExact(settings.getQueryTimeout().toSeconds()));
        }
        return jdbc;
    }

    private static class AuditDetailJdbcTemplate extends JdbcTemplate {
        AuditDetailJdbcTemplate(DataSource dataSource) {
            super(dataSource);
        }

        @Override
        public <T> List<T> query(String sql, RowMapper<T> mapper, Object... args) {
            return super.query(sql, (rs, index) -> {
                T row = mapper.mapRow(rs, index);
                if (row instanceof Map<?, ?> columns && columns.get("detailJson") instanceof Clob) {
                    // Rows.map returns a mutable map. Read the CLOB while its ResultSet and connection are open.
                    @SuppressWarnings("unchecked")
                    Map<String, Object> auditRow = (Map<String, Object>) columns;
                    auditRow.put("detailJson", rs.getString("detail_json"));
                }
                return row;
            }, args);
        }
    }
}

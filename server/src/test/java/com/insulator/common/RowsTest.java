package com.insulator.common;

import com.fasterxml.jackson.databind.SerializationFeature;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.LocalDate;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RowsTest {
    @Test
    void plannedDatePreservesCalendarDayWhenOracleReturnsAMidnightTimestamp() throws Exception {
        var day = LocalDate.of(2026, 12, 29);
        var midnight = Timestamp.from(day.atStartOfDay(ZoneId.of("Asia/Shanghai")).toInstant());
        var rs = mock(ResultSet.class);
        var metadata = mock(ResultSetMetaData.class);
        when(rs.getMetaData()).thenReturn(metadata);
        when(metadata.getColumnCount()).thenReturn(2);
        when(metadata.getColumnLabel(1)).thenReturn("PLANNED_DATE");
        when(metadata.getColumnLabel(2)).thenReturn("CREATED_AT");
        when(rs.getObject(1)).thenReturn(midnight);
        when(rs.getObject(1, LocalDate.class)).thenReturn(day);
        var created = day.atTime(9, 15, 30);
        when(metadata.getColumnType(1)).thenReturn(Types.TIMESTAMP);
        when(metadata.getColumnType(2)).thenReturn(Types.TIMESTAMP);
        when(rs.getObject(2)).thenReturn(new oracle.sql.TIMESTAMP(created));
        when(rs.getObject(2, java.time.LocalDateTime.class)).thenReturn(created);

        var row = Rows.map(rs);
        var json = Jackson2ObjectMapperBuilder.json()
                .featuresToDisable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS).build();
        var payload = json.valueToTree(row);
        assertEquals("2026-12-29", payload.path("plannedDate").asText());
        assertEquals("2026-12-29T09:15:30", payload.path("createdAt").asText());
    }
}

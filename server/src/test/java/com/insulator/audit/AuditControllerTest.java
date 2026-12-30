package com.insulator.audit;

import com.insulator.common.BizException;
import com.insulator.common.PageResult;
import com.insulator.common.Rows;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AuditControllerTest {
    @Test void invalidDateRangesAreRejectedBeforeQuerying() {
        var jdbc=mock(JdbcTemplate.class);
        var audit=new AuditController(jdbc);
        assertThrows(BizException.class,()->audit.list(null,"2026-12-30","2026-12-29",1,20));
        assertThrows(BizException.class,()->audit.list(null,"invalid",null,1,20));
        verifyNoInteractions(jdbc);
    }

    @Test @SuppressWarnings("unchecked") void listTranslatesHistoryAndUsesInclusiveEndDate() {
        var jdbc=mock(JdbcTemplate.class);
        when(jdbc.queryForObject(anyString(),eq(Long.class),any(Object[].class))).thenReturn(41L);
        when(jdbc.query(anyString(),any(RowMapper.class),any(Object[].class)))
                .thenReturn(List.of(Map.of("eventType","USER_PASSWORD_RESET","targetType","USER",
                        "actorId",1,"targetId",2,"detailJson","{\"password\":\"secret\"}")));
        var result=new AuditController(jdbc).list("USER_PASSWORD_RESET","2026-12-01","2026-12-29",2,20);
        var page=(PageResult<Map<String,Object>>)result.data();
        assertEquals(41,page.total());
        assertEquals(2,page.page());
        assertEquals("重置用户密码",page.list().getFirst().get("eventLabel"));
        assertFalse(page.toString().contains("secret"));
        var args=ArgumentCaptor.forClass(Object[].class);
        verify(jdbc).query(anyString(),any(RowMapper.class),args.capture());
        assertArrayEquals(new Object[]{"USER_PASSWORD_RESET",Timestamp.valueOf("2026-12-01 00:00:00"),
                Timestamp.valueOf("2026-12-30 00:00:00"),20L,20},args.getValue());
    }

    @Test void clobPayloadIsReadBeforeConnectionIsClosed() throws Exception {
        var rs=mock(ResultSet.class);
        var metadata=mock(ResultSetMetaData.class);
        when(rs.getMetaData()).thenReturn(metadata);
        when(metadata.getColumnCount()).thenReturn(1);
        when(metadata.getColumnLabel(1)).thenReturn("DETAIL_JSON");
        when(metadata.getColumnType(1)).thenReturn(Types.CLOB);
        when(rs.getString(1)).thenReturn("{\"verdict\":\"PRESENT\"}");
        assertEquals("{\"verdict\":\"PRESENT\"}",Rows.map(rs).get("detailJson"));
        verify(rs,never()).getObject(anyInt());
    }
}

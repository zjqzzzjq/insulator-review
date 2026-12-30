package com.insulator.task;

import com.insulator.review.ProcDao;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TaskControllerTest {
    @Test void detailLoadsLineNameWithoutLosingComputedReviewState() {
        var jdbc=mock(JdbcTemplate.class);
        var controller=new TaskController(jdbc,mock(ProcDao.class));
        when(jdbc.query(anyString(),org.mockito.ArgumentMatchers.<RowMapper<Map<String,Object>>>any(),eq(7L)))
                .thenReturn(List.of(Map.of("taskId",7)));
        controller.detail(7);
        verify(jdbc).query(contains("l.line_name"),any(RowMapper.class),eq(7L));
        verify(jdbc).query(contains("AS display_state"),any(RowMapper.class),eq(7L));
    }

    @Test void filtersOnDisplayedStatusWithoutChangingStoredWorkflowState() {
        var jdbc=mock(JdbcTemplate.class);
        when(jdbc.queryForObject(anyString(),eq(Long.class),any(Object[].class))).thenReturn(0L);
        new TaskController(jdbc,mock(ProcDao.class)).list(1,20,null,"REVIEWED");
        var sql=ArgumentCaptor.forClass(String.class);
        verify(jdbc).queryForObject(sql.capture(),eq(Long.class),any(Object[].class));
        assertTrue(sql.getValue().contains("display_state=?"));
        assertTrue(sql.getValue().contains("'REVIEWED'"));
        assertTrue(sql.getValue().contains("p.reviewed_cnt=p.image_cnt"));
        assertTrue(sql.getValue().contains("p.detected_cnt=p.image_cnt"));
        assertTrue(sql.getValue().contains("'PENDING','RUNNING'"));
        verify(jdbc,never()).update(anyString(),any(Object[].class));
    }
}

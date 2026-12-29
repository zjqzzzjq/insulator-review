package com.insulator.line;

import com.insulator.common.BizException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class LineControllerTest {
    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   ", "　"})
    void missingVoltageIsReportedBeforeWritingToOracle(String voltage) {
        var jdbc = mock(JdbcTemplate.class);
        var controller = new LineController(jdbc);
        var body = new HashMap<String, Object>(Map.of("lineCode", "DEMO-LINE-002",
                "lineName", "1", "startStation", "1", "endStation", "1"));
        body.put("voltageLevel", voltage);
        var error = assertThrows(BizException.class, () -> controller.save(body));
        assertEquals(400, error.getCode());
        assertEquals("请填写电压等级", error.getMessage());
        verifyNoInteractions(jdbc);
    }

    @Test void rejectsOverlongVoltageWhenEditing() {
        var jdbc = mock(JdbcTemplate.class);
        var controller = new LineController(jdbc);
        var error = assertThrows(BizException.class, () -> controller.save(Map.of(
                "lineId", 2, "lineCode", "L-2", "lineName", "1", "voltageLevel", "1".repeat(17))));
        assertEquals("电压等级不能超过 16 个字符", error.getMessage());
        verifyNoInteractions(jdbc);
    }

    private String suggest(String... sortedCodes) {
        var jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(anyString(), eq(String.class))).thenReturn(List.of(sortedCodes));
        return new LineController(jdbc).nextCode().data();
    }

    @Test void keepsPrefixAndPaddingOfLastCode() {
        assertEquals("DEMO-LINE-002", suggest("DEMO-LINE-001"));
        assertEquals("Z-10-010", suggest("A-999", "Z-10-009"));
        assertEquals("0100", suggest("0099"));
    }

    @Test void skipsExistingCodesWhenDigitsRollOverInLexicalOrder() {
        assertEquals("L-1001", suggest("L-1000", "L-999"));
        assertEquals("L-12", suggest("L-10", "L-11", "L-9"));
    }

    @Test void suppliesEditableDefaultsWithoutExceedingTheColumnLength() {
        assertEquals("LINE-001", suggest());
        assertEquals("WEST-001", suggest("WEST"));
        assertEquals("", suggest("9".repeat(32)));
    }
}

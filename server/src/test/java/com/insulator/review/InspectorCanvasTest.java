package com.insulator.review;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.insulator.common.Constants;
import com.insulator.security.RoleInterceptor;
import com.insulator.security.SessionUser;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class InspectorCanvasTest {
    private final SessionUser inspector = new SessionUser(7,"worker","Worker","INSPECTOR");
    private final ProcDao proc = mock(ProcDao.class);
    private final ObjectMapper json = new ObjectMapper();
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final ReviewController controller = new ReviewController(jdbc,proc,json);
    private final org.springframework.test.web.servlet.MockMvc mvc = MockMvcBuilders.standaloneSetup(controller)
            .addInterceptors(new RoleInterceptor(json))
            .setControllerAdvice(new com.insulator.common.GlobalExceptionHandler()).build();

    @Test void inspectorCanOpenQueueAndReachCanvasLookup() throws Exception {
        when(jdbc.queryForObject(anyString(),eq(Long.class),any(Object[].class))).thenReturn(0L);
        mvc.perform(get("/api/review/queue").sessionAttr(Constants.LOGIN_USER,inspector))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0));
        mvc.perform(get("/api/review/123").sessionAttr(Constants.LOGIN_USER,inspector))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(404));
    }

    @Test void inspectorCannotSubmitVerdict() throws Exception {
        mvc.perform(post("/api/review/submit").sessionAttr(Constants.LOGIN_USER,inspector)
                .contentType("application/json").content("{\"runId\":123,\"verdict\":\"ABSENT\",\"items\":[]}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(proc);
    }

    @Test void administratorsAndReviewersCanSubmitFormalReview() throws Exception {
        when(proc.submitReview(123L,8L,"ABSENT","[]","")).thenReturn(55L);
        for (String role:java.util.List.of("ADMIN","REVIEWER")) {
            mvc.perform(post("/api/review/submit")
                    .sessionAttr(Constants.LOGIN_USER,new SessionUser(8,"other","Other",role))
                    .contentType("application/json").content("{\"runId\":123,\"verdict\":\"ABSENT\",\"items\":[]}"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data").value(55));
        }
        verify(proc,times(2)).submitReview(123L,8L,"ABSENT","[]","");
    }

    @Test void administratorCanvasCanReviewCurrentRun() throws Exception {
        when(jdbc.query(anyString(),org.mockito.ArgumentMatchers.<org.springframework.jdbc.core.RowMapper<java.util.Map<String,Object>>>any(),eq(123L)))
                .thenAnswer(call->call.<String>getArgument(0).contains("FROM detection_run")?
                        java.util.List.of(java.util.Map.<String,Object>of("runState","SUCCESS","imageId",5,
                                "taskId",3,"pixelWidth",800,"pixelHeight",600)):java.util.List.of());
        when(jdbc.queryForObject(contains("v_current_run"),eq(Integer.class),eq(123L))).thenReturn(1);
        for (String role:java.util.List.of("ADMIN","REVIEWER")) {
            mvc.perform(get("/api/review/123")
                    .sessionAttr(Constants.LOGIN_USER,new SessionUser(8,"other","Other",role)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data.canReview").value(true));
        }
        mvc.perform(get("/api/review/123").sessionAttr(Constants.LOGIN_USER,inspector))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.canReview").value(false));
        when(jdbc.queryForObject(contains("v_current_run"),eq(Integer.class),eq(123L))).thenReturn(0);
        mvc.perform(get("/api/review/123")
                .sessionAttr(Constants.LOGIN_USER,new SessionUser(8,"admin","Admin","ADMIN")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.canReview").value(false));
    }

    @Test void annotationEndpointIsSeparateFromFormalReview() throws Exception {
        for (String role:java.util.List.of("REVIEWER")) {
            mvc.perform(post("/api/review/123/annotations")
                    .sessionAttr(Constants.LOGIN_USER,new SessionUser(8,"other","Other",role))
                    .contentType("application/json").content("{\"boxes\":[]}"))
                    .andExpect(status().isForbidden());
        }
        mvc.perform(post("/api/review/123/annotations")
                .sessionAttr(Constants.LOGIN_USER,new SessionUser(8,"admin","Admin","ADMIN"))
                .contentType("application/json").content("{\"boxes\":[]}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(404));
        mvc.perform(post("/api/review/123/annotations").sessionAttr(Constants.LOGIN_USER,inspector)
                .contentType("application/json").content("{\"boxes\":[]}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(404));
        verifyNoInteractions(proc);
    }

    @Test void cannotReplaceAnnotationsAfterReviewOrRedetection() throws Exception {
        when(jdbc.queryForList(anyString(),eq(123L))).thenReturn(java.util.List.of(
                java.util.Map.of("PIXEL_WIDTH",800,"PIXEL_HEIGHT",600)));
        when(jdbc.queryForObject(contains("v_current_run"),eq(Integer.class),eq(123L))).thenReturn(0);
        mvc.perform(post("/api/review/123/annotations").sessionAttr(Constants.LOGIN_USER,inspector)
                .contentType("application/json").content("{\"boxes\":[]}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(409));
        verify(jdbc,never()).update(anyString(),any(Object[].class));
    }

    @Test void validatesOriginalImageBounds() {
        new ReviewController.Annotation(0,0,100,80).validate(100,80);
        for (var box:java.util.List.of(new ReviewController.Annotation(1,1,4,8),
                new ReviewController.Annotation(0,0,101,80),new ReviewController.Annotation(-1,0,50,80))) {
            org.junit.jupiter.api.Assertions.assertThrows(com.insulator.common.BizException.class,
                    ()->box.validate(100,80));
        }
    }
}

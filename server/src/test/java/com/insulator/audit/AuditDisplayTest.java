package com.insulator.audit;

import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AuditDisplayTest {
    @Test void timestampIsStableAcrossJsonSerializerSettings() {
        var row=new LinkedHashMap<String,Object>(Map.of("eventType","TASK_ARCHIVE",
                "occurredAt",java.time.LocalDateTime.of(2026,12,30,15,1,8)));
        assertEquals("2026-12-30 15:01:08",AuditDisplay.present(row).get("occurredAt"));
    }

    @Test void oldPasswordResetHasChineseExplanationAndCurrentIdentity() {
        var result=AuditDisplay.present(new LinkedHashMap<>(Map.of(
                "eventType","USER_PASSWORD_RESET","targetType","USER","actorId",1,
                "actorUsername","admin","actorDisplayName","管理员",
                "targetId",2,"targetUsername","worker","targetDisplayName","张三")));
        assertEquals("重置用户密码",result.get("eventLabel"));
        assertEquals("管理员（admin）",result.get("actorLabel"));
        assertEquals("张三（worker）",result.get("targetLabel"));
        assertTrue(result.get("summary").toString().contains("密码内容不记录"));
        assertTrue(result.get("fields").toString().contains("未记录"));
        assertFalse(result.containsKey("detailJson"));
    }

    @Test void snapshotsSurviveRenamingAndOnlyAllowedFieldsAreReturned() {
        var row=new LinkedHashMap<String,Object>(Map.of("eventType","USER_WITHDRAW",
                "targetType","USER","targetId",2,"actorId",1,
                "targetUsername","renamed","targetDisplayName","新姓名",
                "detailJson","{\"targetUsername\":\"worker\",\"targetDisplayName\":\"原姓名\","
                    +"\"actorUsername\":\"admin\",\"actorDisplayName\":\"管理员\","
                    +"\"previousStatus\":\"DISABLED\",\"nextStatus\":\"WITHDRAWN\","
                    +"\"password\":\"secret\",\"unexpected\":\"hidden\"}"));
        var result=AuditDisplay.present(row);
        assertEquals("原姓名（worker）",result.get("targetLabel"));
        assertTrue(result.get("fields").toString().contains("停用 → 已注销"));
        assertFalse(result.toString().contains("secret"));
        assertFalse(result.toString().contains("hidden"));
    }

    @Test void reviewLinksUseJoinedRunInsteadOfReviewId() {
        var result=AuditDisplay.present(new LinkedHashMap<>(Map.of("eventType","REVIEW_SUBMIT",
                "targetType","IMAGE_REVIEW","targetId",999,"runId",17,"imageId",21,
                "taskId",3,"taskCode","TASK-3","lineName","一号线路","verdict","PRESENT")));
        assertEquals("workbench.html?runId=17",result.get("canvasUrl"));
        assertEquals("task-detail.html?id=3",result.get("taskUrl"));
        assertTrue(result.get("fields").toString().contains("发现绝缘子串"));
        assertFalse(result.get("fields").toString().contains("PRESENT"));
    }

    @Test void malformedAndUnknownHistoryStillHasUsefulChineseDetails() {
        var result=AuditDisplay.present(new LinkedHashMap<>(Map.of("eventType","FUTURE_EVENT",
                "targetType","UNKNOWN","actorId",8,"targetId",9,"detailJson","not-json")));
        assertEquals("其他操作",result.get("eventLabel"));
        assertTrue(result.get("actorLabel").toString().contains("历史账号"));
        assertTrue(result.get("fields").toString().contains("无法读取"));
        assertFalse(result.toString().contains("not-json"));
        assertFalse(result.containsKey("canvasUrl"));
    }
}

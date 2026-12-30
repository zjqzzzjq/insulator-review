package com.insulator.audit;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/** Converts stored audit codes into a bounded, human-readable view without exposing raw payloads. */
final class AuditDisplay {
    private static final ObjectMapper JSON=new ObjectMapper();
    private AuditDisplay() {}

    static Map<String,Object> present(Map<String,Object> row) {
        var result=new LinkedHashMap<String,Object>();
        result.put("eventId",row.get("eventId"));
        Object time=row.get("occurredAt");
        result.put("occurredAt",time instanceof LocalDateTime date
                ?date.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")):time);
        String event=value(row.get("eventType")), type=value(row.get("targetType"));
        JsonNode detail=JSON.createObjectNode();
        boolean broken=false;
        if (!value(row.get("detailJson")).isBlank()) {
            try {
                detail=JSON.readTree(value(row.get("detailJson")));
                if (detail==null || !detail.isObject()) { detail=JSON.createObjectNode(); broken=true; }
            } catch (Exception ignored) { broken=true; }
        }
        result.put("eventLabel",switch(event) {
            case "REVIEW_SUBMIT" -> "提交图片复核";
            case "TASK_ARCHIVE" -> "归档巡检任务";
            case "USER_PASSWORD_RESET" -> "重置用户密码";
            case "USER_WITHDRAW" -> "注销用户账号";
            default -> "其他操作";
        });
        String targetTypeLabel=switch(type) {
            case "IMAGE_REVIEW" -> "图片复核";
            case "INSPECTION_TASK" -> "巡检任务";
            case "USER" -> "用户账号";
            default -> "业务记录";
        };
        result.put("targetTypeLabel",targetTypeLabel);
        boolean actorSnapshot=detail.hasNonNull("actorUsername");
        boolean targetSnapshot=detail.hasNonNull("targetUsername");
        result.put("actorLabel",identity(actorSnapshot?detail.path("actorDisplayName").asText():row.get("actorDisplayName"),
                actorSnapshot?detail.path("actorUsername").asText():row.get("actorUsername"),row.get("actorId"),true));
        var fields=new ArrayList<Map<String,String>>();
        add(fields,"记录编号",row.get("eventId"));
        add(fields,"操作人编号",row.get("actorId"));
        add(fields,"对象编号",row.get("targetId"));
        String summary;
        if ("USER".equals(type)) {
            result.put("targetLabel",identity(targetSnapshot?detail.path("targetDisplayName").asText():row.get("targetDisplayName"),
                    targetSnapshot?detail.path("targetUsername").asText():row.get("targetUsername"),row.get("targetId"),false));
            if ("USER_PASSWORD_RESET".equals(event)) {
                summary="管理员已重置该账号的登录密码，密码内容不记录。";
                add(fields,"处理结果","原密码已失效，账号状态保持不变");
            } else if ("USER_WITHDRAW".equals(event)) {
                summary="管理员已注销该账号，登录权限已撤销。";
                add(fields,"数据处理","保留巡检、复核与审计记录");
            } else summary="已记录一次账号操作。";
            if (detail.hasNonNull("targetRole")) add(fields,"操作时角色",role(detail.path("targetRole").asText()));
            if (detail.hasNonNull("previousStatus") && detail.hasNonNull("nextStatus"))
                add(fields,"账号状态",status(detail.path("previousStatus").asText())+" → "+status(detail.path("nextStatus").asText()));
        } else if ("IMAGE_REVIEW".equals(type)) {
            result.put("targetLabel",row.get("imageId")==null?"图片复核记录 "+value(row.get("targetId")):"图片 "+value(row.get("imageId")));
            summary="已提交图片复核结论及人工处理结果。";
            String verdict=value(row.get("verdict"));
            if (verdict.isBlank()) verdict=detail.path("verdict").asText();
            add(fields,"复核结论",switch(verdict) {
                case "PRESENT" -> "发现绝缘子串";
                case "ABSENT" -> "未发现绝缘子串";
                case "UNREADABLE" -> "无法判读";
                default -> "历史记录未保存结论";
            });
            add(fields,"复核备注",row.get("noteText"));
            for (String[] count:new String[][]{{"keepCnt","保留框数"},{"rejectCnt","驳回框数"},
                    {"adjustCnt","调整框数"},{"addCnt","人工补框数"}}) add(fields,count[1],row.get(count[0]));
            if (positiveId(row.get("runId"))) result.put("canvasUrl","workbench.html?runId="+row.get("runId"));
            else add(fields,"图片入口","关联图片或检测轮次已删除，无法打开画布");
        } else if ("INSPECTION_TASK".equals(type)) {
            result.put("targetLabel",value(row.get("taskCode")).isBlank()?"巡检任务 "+value(row.get("targetId")):row.get("taskCode"));
            summary="该巡检任务已归档。";
        } else {
            result.put("targetLabel",targetTypeLabel+" "+value(row.get("targetId")));
            summary="已保存操作记录，暂未配置此类操作的中文说明。";
        }
        add(fields,"所属线路",row.get("lineName"));
        add(fields,"任务编号",row.get("taskCode"));
        add(fields,"图片编号",row.get("imageId"));
        add(fields,"检测轮次编号",row.get("runId"));
        if (positiveId(row.get("taskId"))) result.put("taskUrl","task-detail.html?id="+row.get("taskId"));
        if (!actorSnapshot || ("USER".equals(type) && !targetSnapshot))
            add(fields,"历史资料说明","此记录未记录完整的操作时账号资料，姓名和账号按现有资料显示");
        if (broken) add(fields,"详情状态","原始补充内容无法读取，已展示可确认的信息");
        result.put("summary",summary);
        result.put("fields",fields);
        return result;
    }

    private static String identity(Object name,Object username,Object id,boolean actor) {
        String n=value(name),u=value(username);
        if (!u.isBlank()) return n.isBlank()||n.equals(u)?u:n+"（"+u+"）";
        if (!n.isBlank()) return n;
        return id==null?(actor?"系统操作":"历史账号（资料不可用）"):"历史账号（编号 "+id+"，资料不可用）";
    }
    private static void add(List<Map<String,String>> fields,String label,Object value) {
        String text=value(value);
        if (!text.isBlank()) fields.add(Map.of("label",label,"value",text));
    }
    private static String value(Object value) { return value==null?"":String.valueOf(value); }
    private static boolean positiveId(Object id) {
        return id instanceof Number n && n.longValue()>0 && value(id).matches("[0-9]+");
    }
    private static String role(String role) {
        return switch(role) { case "ADMIN" -> "管理员"; case "INSPECTOR" -> "巡检员"; case "REVIEWER" -> "复核员"; default -> "未知角色"; };
    }
    private static String status(String status) {
        return switch(status) { case "ACTIVE" -> "启用"; case "DISABLED" -> "停用"; case "LOCKED" -> "锁定"; case "WITHDRAWN" -> "已注销"; default -> "未知状态"; };
    }
}

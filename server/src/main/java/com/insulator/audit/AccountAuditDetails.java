package com.insulator.audit;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.insulator.security.SessionUser;
import java.util.LinkedHashMap;
import java.util.Map;

public final class AccountAuditDetails {
    private static final ObjectMapper JSON=new ObjectMapper();
    private AccountAuditDetails() {}

    public static String snapshot(SessionUser actor,Map<String,Object> target,String nextStatus) {
        var fields=new LinkedHashMap<String,Object>();
        fields.put("actorUsername",actor.username());
        fields.put("actorDisplayName",actor.displayName());
        fields.put("targetUsername",target.get("USERNAME"));
        fields.put("targetDisplayName",target.get("DISPLAY_NAME"));
        fields.put("targetRole",target.get("ROLE_CODE"));
        fields.put("previousStatus",target.get("STATUS"));
        fields.put("nextStatus",nextStatus);
        try { return JSON.writeValueAsString(fields); }
        catch (JsonProcessingException ex) { throw new IllegalStateException("无法保存账号操作记录",ex); }
    }
}

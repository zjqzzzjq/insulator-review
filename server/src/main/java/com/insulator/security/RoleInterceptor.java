package com.insulator.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.insulator.common.Constants;
import com.insulator.common.Result;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

@Component
public class RoleInterceptor implements HandlerInterceptor {
    private final ObjectMapper mapper;
    public RoleInterceptor(ObjectMapper mapper) { this.mapper = mapper; }
    @Override public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws IOException {
        if (!(handler instanceof HandlerMethod method)) return true;
        RequireRole required = AnnotatedElementUtils.findMergedAnnotation(method.getMethod(), RequireRole.class);
        if (required == null) required = AnnotatedElementUtils.findMergedAnnotation(method.getBeanType(), RequireRole.class);
        if (required == null) return true;
        Object value = request.getSession(false) == null ? null : request.getSession(false).getAttribute(Constants.LOGIN_USER);
        if (value instanceof SessionUser user &&
                (Constants.ADMIN.equals(user.roleCode()) ||
                 java.util.Arrays.asList(required.value()).contains(user.roleCode()))) return true;
        response.setStatus(403); response.setCharacterEncoding("UTF-8"); response.setContentType("application/json;charset=UTF-8");
        mapper.writeValue(response.getWriter(), Result.fail(403, "无权限执行该操作"));
        return false;
    }
}

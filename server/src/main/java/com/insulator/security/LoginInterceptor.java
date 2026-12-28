package com.insulator.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.insulator.common.Constants;
import com.insulator.common.Result;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

@Component
public class LoginInterceptor implements HandlerInterceptor {
    private final ObjectMapper mapper;
    private final AccountStatusLookup accountStatusLookup;
    public LoginInterceptor(ObjectMapper mapper, AccountStatusLookup accountStatusLookup) { this.mapper = mapper; this.accountStatusLookup = accountStatusLookup; }
    @Override public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws IOException {
        var session=request.getSession(false);
        if (session != null && session.getAttribute(Constants.LOGIN_USER) instanceof SessionUser user) {
            if (accountStatusLookup.isActive(user.userId())) return true;
            session.invalidate();
        }
        response.setStatus(401); response.setCharacterEncoding("UTF-8"); response.setContentType("application/json;charset=UTF-8");
        mapper.writeValue(response.getWriter(), Result.fail(401, "请先登录"));
        return false;
    }
}

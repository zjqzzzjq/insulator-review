package com.insulator.config;

import com.insulator.security.LoginInterceptor;
import com.insulator.security.RoleInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebConfig implements WebMvcConfigurer {
    private final LoginInterceptor login;
    private final RoleInterceptor role;
    public WebConfig(LoginInterceptor login, RoleInterceptor role) { this.login = login; this.role = role; }
    @Override public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(login).addPathPatterns("/api/**").excludePathPatterns("/api/auth/login", "/api/auth/register");
        registry.addInterceptor(role).addPathPatterns("/api/**").excludePathPatterns("/api/auth/login", "/api/auth/register");
    }
}

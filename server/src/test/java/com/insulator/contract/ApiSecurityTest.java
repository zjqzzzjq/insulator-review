package com.insulator.contract;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.insulator.common.Constants;
import com.insulator.security.LoginInterceptor;
import com.insulator.security.RequireRole;
import com.insulator.security.RoleInterceptor;
import com.insulator.security.SessionUser;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import static org.mockito.Mockito.when;
import com.insulator.security.AccountStatusLookup;

@WebMvcTest(controllers=ApiSecurityTest.ProbeController.class)
@Import({LoginInterceptor.class,RoleInterceptor.class,ApiSecurityTest.InterceptorConfig.class,ApiSecurityTest.ProbeController.class})
class ApiSecurityTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @MockBean AccountStatusLookup accountStatusLookup;
    @Test void unauthenticatedApiRequestsReturn401Json() throws Exception {
        mvc.perform(get("/api/probe" )).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value(401));
    }
    @Test void anAuthenticatedInspectorCanReadButCannotCallAdminRoute() throws Exception {
        when(accountStatusLookup.isActive(12L)).thenReturn(true);
        var cookie=mvc.perform(get("/api/probe").sessionAttr(Constants.LOGIN_USER,new SessionUser(12,"inspector","巡检员","INSPECTOR")))
                .andExpect(status().isOk()).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content().string("visible")).andReturn().getRequest().getSession(false);
        mvc.perform(post("/api/probe/admin").session((org.springframework.mock.web.MockHttpSession)cookie))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value(403));
    }
    @Test void aSessionForAnInactiveAccountIsRejectedAndInvalidated() throws Exception {
        when(accountStatusLookup.isActive(13L)).thenReturn(false);
        var session=new org.springframework.mock.web.MockHttpSession();
        session.setAttribute(Constants.LOGIN_USER,new SessionUser(13,"withdrawn","Removed","INSPECTOR"));
        mvc.perform(get("/api/probe").session(session)).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value(401));
        org.junit.jupiter.api.Assertions.assertTrue(session.isInvalid());
    }
    @Test void administratorInheritsAllRolePermissions() throws Exception {
        when(accountStatusLookup.isActive(14L)).thenReturn(true);
        var admin=new SessionUser(14,"admin","Admin","ADMIN");
        for (String route:java.util.List.of("admin","reviewer","inspector")) {
            mvc.perform(post("/api/probe/"+route).sessionAttr(Constants.LOGIN_USER,admin))
                    .andExpect(status().isOk());
        }
    }
    @org.springframework.web.bind.annotation.RestController @RequestMapping("/api/probe") static class ProbeController {
        @GetMapping String get(){return "visible";}
        @PostMapping("/admin") @RequireRole("ADMIN") String admin(){return "hidden";}
        @PostMapping("/reviewer") @RequireRole("REVIEWER") String reviewer(){return "review";}
        @PostMapping("/inspector") @RequireRole("INSPECTOR") String inspector(){return "inspect";}
    }
    @org.springframework.context.annotation.Configuration static class InterceptorConfig implements WebMvcConfigurer {
        private final LoginInterceptor login;private final RoleInterceptor role;
        InterceptorConfig(LoginInterceptor login,RoleInterceptor role){this.login=login;this.role=role;}
        @Override public void addInterceptors(InterceptorRegistry registry){registry.addInterceptor(login).addPathPatterns("/api/**");registry.addInterceptor(role).addPathPatterns("/api/**");}
    }
}

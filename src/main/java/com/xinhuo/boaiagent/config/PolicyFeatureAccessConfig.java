package com.xinhuo.boaiagent.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** 深度分析等账号功能要求已登录会话，游客只访问公开问答。 */
@Configuration
public class PolicyFeatureAccessConfig implements WebMvcConfigurer {
    @Override public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new LoginRequired())
                .addPathPatterns("/ai/research/**", "/ai/preparation/**", "/ai/files/**", "/ai/observability/**");
    }

    public static final class LoginRequired implements HandlerInterceptor {
        @Override public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
            if ("OPTIONS".equals(request.getMethod()) || request.getUserPrincipal() != null) return true;
            response.setStatus(401);
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"code\":\"LOGIN_REQUIRED\",\"message\":\"此功能需要登录，请先登录账号\"}");
            return false;
        }
    }
}

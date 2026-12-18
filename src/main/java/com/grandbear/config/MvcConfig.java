package com.grandbear.config;

import com.grandbear.interceptor.LoginInterceptor;
import com.grandbear.interceptor.RefreshTokenInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import javax.annotation.Resource;

@Configuration
public class MvcConfig implements WebMvcConfigurer {

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // 1. 刷新 Token 拦截器（最先执行）
        registry.addInterceptor(new RefreshTokenInterceptor(stringRedisTemplate))
                .addPathPatterns("/**")
                .order(0);

        // 2. 登录拦截器（放行公开接口、静态首页与 Knife4j 文档路径）
        registry.addInterceptor(new LoginInterceptor())
                .excludePathPatterns(
                        "/",
                        "/index.html",
                        "/favicon.ico",
                        "/error",
                        "/user/code",
                        "/user/login",
                        "/category/**",
                        "/venue/nearby",
                        "/venue/search",
                        "/venue/city/**",
                        "/voucher/list/**",
                        "/voucher/mall",
                        "/meetup/list",
                        "/ai/chat",
                        "/post/hot",
                        "/doc.html",
                        "/webjars/**",
                        "/swagger-resources/**",
                        "/v2/api-docs"
                ).order(1);
    }
}
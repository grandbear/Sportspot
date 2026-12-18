package com.grandbear.interceptor;

import com.grandbear.utils.UserHolder;
import org.springframework.web.servlet.HandlerInterceptor;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

public class LoginInterceptor implements HandlerInterceptor {

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        // 放行未登录用户查询单个场馆详情 GET /venue/{id}，同时拦截 POST/PUT /venue
        if ("GET".equalsIgnoreCase(request.getMethod()) && request.getRequestURI().matches("^/venue/\\d+$")) {
            return true;
        }
        if (UserHolder.getUser() == null) {
            response.setStatus(401);
            return false;
        }
        return true;
    }
}
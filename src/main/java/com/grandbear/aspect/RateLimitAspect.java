package com.grandbear.aspect;

import cn.hutool.core.lang.UUID;
import cn.hutool.core.util.StrUtil;
import com.grandbear.annotation.RateLimit;
import com.grandbear.dto.UserDTO;
import com.grandbear.utils.RedisConstants;
import com.grandbear.utils.UserHolder;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import javax.annotation.Resource;
import javax.servlet.http.HttpServletRequest;
import java.util.Collections;

@Slf4j
@Aspect
@Component
public class RateLimitAspect {

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    private static final DefaultRedisScript<Long> RATE_LIMIT_SCRIPT;

    static {
        RATE_LIMIT_SCRIPT = new DefaultRedisScript<>();
        RATE_LIMIT_SCRIPT.setLocation(new ClassPathResource("lua/rate_limit.lua"));
        RATE_LIMIT_SCRIPT.setResultType(Long.class);
    }

    @Around("@annotation(rateLimit)")
    public Object around(ProceedingJoinPoint point, RateLimit rateLimit) throws Throwable {
        String keyPrefix = StrUtil.isNotBlank(rateLimit.key())
                ? rateLimit.key()
                : point.getSignature().getName();

        // 根据限流维度拼接唯一标识
        String identifier = getIdentifier(rateLimit.limitType());
        String redisKey = RedisConstants.RATE_LIMIT_KEY + keyPrefix + ":" + identifier;

        long now = System.currentTimeMillis();
        long windowStart = now - rateLimit.time() * 1000L;
        String member = now + ":" + UUID.randomUUID().toString(true);

        Long allowed = stringRedisTemplate.execute(
                RATE_LIMIT_SCRIPT,
                Collections.singletonList(redisKey),
                String.valueOf(now),
                String.valueOf(windowStart),
                String.valueOf(rateLimit.count()),
                String.valueOf(rateLimit.time()),
                member
        );

        if (allowed == null || allowed == 0L) {
            log.warn("触发限流拦截：key={}", redisKey);
            throw new RuntimeException("操作过于频繁，请稍后再试");
        }
        return point.proceed();
    }

    private String getIdentifier(RateLimit.LimitType limitType) {
        if (limitType == RateLimit.LimitType.USER_ID) {
            UserDTO user = UserHolder.getUser();
            if (user != null) {
                return String.valueOf(user.getId());
            }
        }
        ServletRequestAttributes attributes = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attributes == null) {
            return "unknown";
        }
        HttpServletRequest request = attributes.getRequest();
        String ip = request.getHeader("X-Forwarded-For");
        return StrUtil.isNotBlank(ip) ? ip.split(",")[0].trim() : request.getRemoteAddr();
    }
}
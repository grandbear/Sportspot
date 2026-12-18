package com.grandbear.annotation;

import java.lang.annotation.*;

@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface RateLimit {

    /** 限流业务前缀 */
    String key() default "";

    /** 时间窗口（秒），默认 60 秒 */
    int time() default 60;

    /** 窗口内允许的最大请求次数，默认 5 次 */
    int count() default 5;

    /** 限流维度：默认按 IP，也可按 USER_ID */
    LimitType limitType() default LimitType.IP;

    enum LimitType {
        IP,
        USER_ID
    }
}
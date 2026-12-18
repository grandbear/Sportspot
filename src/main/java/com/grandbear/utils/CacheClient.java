package com.grandbear.utils;

import cn.hutool.core.util.BooleanUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.grandbear.dto.RedisData;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

@Slf4j
@Component
public class CacheClient {

    private final StringRedisTemplate stringRedisTemplate;

    private static final ExecutorService CACHE_REBUILD_EXECUTOR = Executors.newFixedThreadPool(10);

    public CacheClient(StringRedisTemplate stringRedisTemplate) {
        this.stringRedisTemplate = stringRedisTemplate;
    }

    public void set(String key, Object value, Long time, TimeUnit unit) {
        stringRedisTemplate.opsForValue().set(key, JSONUtil.toJsonStr(value), time, unit);
    }

    public void setWithLogicalExpire(String key, Object value, Long time, TimeUnit unit) {
        RedisData redisData = new RedisData();
        redisData.setData(value);
        redisData.setExpireTime(LocalDateTime.now().plusSeconds(unit.toSeconds(time)));
        stringRedisTemplate.opsForValue().set(key, JSONUtil.toJsonStr(redisData));
    }

    /**
     * 基于逻辑过期 + Redis 互斥锁异步重建解决缓存击穿
     */
    public <R, ID> R queryWithLogicalExpire(
            String keyPrefix, ID id, Class<R> type,
            Function<ID, R> dbFallback, Long time, TimeUnit unit) {
        String key = keyPrefix + id;
        String json = stringRedisTemplate.opsForValue().get(key);

        // 未命中缓存：回源查库并写入逻辑过期缓存（兼容首次访问）
        if (StrUtil.isBlank(json)) {
            R r = dbFallback.apply(id);
            if (r != null) {
                this.setWithLogicalExpire(key, r, time, unit);
            }
            return r;
        }

        // 命中缓存，反序列化判断是否逻辑过期
        RedisData redisData = JSONUtil.toBean(json, RedisData.class);
        R r = JSONUtil.toBean((JSONObject) redisData.getData(), type);
        LocalDateTime expireTime = redisData.getExpireTime();
        if (expireTime.isAfter(LocalDateTime.now())) {
            // 未过期，直接返回
            return r;
        }

        // 已过期，尝试获取互斥锁开启异步重建（使用 SETNX + TTL，支持主线程加锁、子线程释放）
        String lockKey = "lock:cache:" + key;
        if (tryLock(lockKey)) {
            boolean submitted = false;
            try {
                // 双重检查：防止刚拿到锁时已被其他线程重建完
                String latestJson = stringRedisTemplate.opsForValue().get(key);
                if (StrUtil.isNotBlank(latestJson)) {
                    RedisData latestData = JSONUtil.toBean(latestJson, RedisData.class);
                    if (latestData.getExpireTime().isAfter(LocalDateTime.now())) {
                        return JSONUtil.toBean((JSONObject) latestData.getData(), type);
                    }
                }
                CACHE_REBUILD_EXECUTOR.submit(() -> {
                    try {
                        R latest = dbFallback.apply(id);
                        if (latest != null) {
                            this.setWithLogicalExpire(key, latest, time, unit);
                        }
                    } catch (Exception e) {
                        log.error("异步重建缓存异常：key={}", key, e);
                    } finally {
                        unlock(lockKey);
                    }
                });
                submitted = true;
            } finally {
                // 若双重检查命中提前返回，或任务提交失败，由主线程立即释放锁
                if (!submitted) {
                    unlock(lockKey);
                }
            }
        }
        // 先返回旧数据保证高可用
        return r;
    }

    private boolean tryLock(String key) {
        Boolean flag = stringRedisTemplate.opsForValue().setIfAbsent(key, "1", 10, TimeUnit.SECONDS);
        return BooleanUtil.isTrue(flag);
    }

    private void unlock(String key) {
        stringRedisTemplate.delete(key);
    }
}
local key = KEYS[1]
local now = tonumber(ARGV[1])
local windowStart = tonumber(ARGV[2])
local maxCount = tonumber(ARGV[3])
local ttl = tonumber(ARGV[4])
local member = ARGV[5]

-- 1. 清除时间窗口之外的旧记录
redis.call('ZREMRANGEBYSCORE', key, 0, windowStart)
-- 2. 统计当前窗口内的请求数
local currentCount = redis.call('ZCARD', key)
-- 3. 超限返回 0
if currentCount >= maxCount then
    return 0
end
-- 4. 未超限：写入本次请求时间戳（用唯一member防止同毫秒覆盖），刷新过期时间
redis.call('ZADD', key, now, member)
redis.call('EXPIRE', key, ttl)
return 1
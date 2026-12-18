-- 1. 参数列表
local voucherId = ARGV[1]
local userId = ARGV[2]
local orderId = ARGV[3]

-- 2. 数据 Key
local stockKey = 'seckill:stock:' .. voucherId
local orderKey = 'seckill:order:' .. voucherId

-- 3. 判断库存是否充足
local stock = redis.call('get', stockKey)
if (not stock or tonumber(stock) <= 0) then
    -- 库存不足，返回 1
    return 1
end

-- 4. 判断用户是否重复下单（一人一单）
if (redis.call('sismember', orderKey, userId) == 1) then
    -- 重复下单，返回 2
    return 2
end

-- 5. 扣减库存 + 记录下单用户
redis.call('incrby', stockKey, -1)
redis.call('sadd', orderKey, userId)

-- 6. 发送订单消息到 Redis Stream 队列
redis.call('xadd', 'stream.orders', '*', 'userId', userId, 'voucherId', voucherId, 'id', orderId)
return 0
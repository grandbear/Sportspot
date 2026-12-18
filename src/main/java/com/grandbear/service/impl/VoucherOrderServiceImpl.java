package com.grandbear.service.impl;

import cn.hutool.core.bean.BeanUtil;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.grandbear.common.Result;
import com.grandbear.entity.VenueVoucher;
import com.grandbear.entity.VoucherOrder;
import com.grandbear.mapper.VoucherOrderMapper;
import com.grandbear.service.IVenueVoucherService;
import com.grandbear.service.IVoucherOrderService;
import com.grandbear.utils.RedisConstants;
import com.grandbear.utils.RedisIdWorker;
import com.grandbear.utils.UserHolder;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RBlockingDeque;
import org.redisson.api.RDelayedQueue;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.connection.stream.*;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.PostConstruct;
import javax.annotation.PreDestroy;
import javax.annotation.Resource;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

@Slf4j
@Service
public class VoucherOrderServiceImpl extends ServiceImpl<VoucherOrderMapper, VoucherOrder>
        implements IVoucherOrderService {

    private static final String STREAM_ORDERS_KEY = "stream.orders";
    private static final String STREAM_GROUP = "g1";
    private static final String STREAM_CONSUMER = "c1";
    private static final String ORDER_DELAY_QUEUE_KEY = "order:delay:queue";

    private static final DefaultRedisScript<Long> SECKILL_SCRIPT;

    static {
        SECKILL_SCRIPT = new DefaultRedisScript<>();
        SECKILL_SCRIPT.setLocation(new ClassPathResource("lua/seckill.lua"));
        SECKILL_SCRIPT.setResultType(Long.class);
    }

    private static final ExecutorService SECKILL_ORDER_EXECUTOR = Executors.newSingleThreadExecutor();
    private static final ExecutorService DELAY_CANCEL_EXECUTOR = Executors.newSingleThreadExecutor();
    private volatile boolean running = true;

    /** 订单超时自动关单时间（秒）：本地联调默认 60 秒，生产可在 application.yaml 配置为 900（15分钟） */
    @Value("${seckill.order-timeout-seconds:60}")
    private long orderTimeoutSeconds;

    @Resource
    private IVenueVoucherService venueVoucherService;

    @Resource
    private RedisIdWorker redisIdWorker;

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    @Resource
    private RedissonClient redissonClient;

    /** 自注入代理对象，确保异步线程调用 @Transactional 生效且永不为 null */
    @Resource
    @Lazy
    private IVoucherOrderService proxy;

    private RBlockingDeque<Long> orderBlockingDeque;
    private RDelayedQueue<Long> orderDelayedQueue;

    @PostConstruct
    private void init() {
        initStreamGroup();
        orderBlockingDeque = redissonClient.getBlockingDeque(ORDER_DELAY_QUEUE_KEY);
        orderDelayedQueue = redissonClient.getDelayedQueue(orderBlockingDeque);
        SECKILL_ORDER_EXECUTOR.submit(new VoucherOrderHandler());
        DELAY_CANCEL_EXECUTOR.submit(new OrderTimeoutHandler());
    }

    @PreDestroy
    private void destroy() {
        running = false;
        SECKILL_ORDER_EXECUTOR.shutdownNow();
        DELAY_CANCEL_EXECUTOR.shutdownNow();
        if (orderDelayedQueue != null) {
            orderDelayedQueue.destroy();
        }
    }

    private void initStreamGroup() {
        try {
            if (Boolean.FALSE.equals(stringRedisTemplate.hasKey(STREAM_ORDERS_KEY))) {
                RecordId initId = stringRedisTemplate.opsForStream()
                        .add(STREAM_ORDERS_KEY, Collections.singletonMap("init", "1"));
                stringRedisTemplate.opsForStream()
                        .createGroup(STREAM_ORDERS_KEY, ReadOffset.from("0"), STREAM_GROUP);
                if (initId != null) {
                    stringRedisTemplate.opsForStream().delete(STREAM_ORDERS_KEY, initId);
                }
                log.info("自动初始化 Redis Stream [{}] 及消费者组 [{}] 成功", STREAM_ORDERS_KEY, STREAM_GROUP);
            } else {
                stringRedisTemplate.opsForStream()
                        .createGroup(STREAM_ORDERS_KEY, ReadOffset.from("0"), STREAM_GROUP);
            }
        } catch (Exception e) {
            log.debug("Redis Stream 消费者组 [{}] 已存在或无需重复创建", STREAM_GROUP);
        }
    }

    @Override
    public Result seckillVoucher(Long voucherId) {
        VenueVoucher voucher = venueVoucherService.getById(voucherId);
        if (voucher == null || !Integer.valueOf(1).equals(voucher.getType())) {
            return Result.fail("秒杀券不存在！");
        }
        LocalDateTime now = LocalDateTime.now();
        if (voucher.getBeginTime() != null && now.isBefore(voucher.getBeginTime())) {
            return Result.fail("秒杀尚未开始！");
        }
        if (voucher.getEndTime() != null && now.isAfter(voucher.getEndTime())) {
            return Result.fail("秒杀已经结束！");
        }

        Long userId = UserHolder.getUser().getId();
        long orderId = redisIdWorker.nextId("order");
        Long result = stringRedisTemplate.execute(
                SECKILL_SCRIPT,
                Collections.emptyList(),
                voucherId.toString(), userId.toString(), String.valueOf(orderId)
        );

        int r = result == null ? 1 : result.intValue();
        if (r != 0) {
            return Result.fail(r == 1 ? "库存不足！" : "不能重复下单！");
        }

        return Result.ok(String.valueOf(orderId));
    }

    @Override
    public Result buyVoucher(Long voucherId) {
        VenueVoucher voucher = venueVoucherService.getById(voucherId);
        if (voucher == null || !Integer.valueOf(1).equals(voucher.getStatus())) {
            return Result.fail("套餐不存在或已下架！");
        }
        // 如果是秒杀特价券，走 Lua + Stream 高并发秒杀链路
        if (Integer.valueOf(1).equals(voucher.getType())) {
            return seckillVoucher(voucherId);
        }
        // 常规套餐直接生成订单并投递延迟关单队列
        Long userId = UserHolder.getUser().getId();
        long orderId = redisIdWorker.nextId("order");
        VoucherOrder order = new VoucherOrder();
        order.setId(orderId);
        order.setUserId(userId);
        order.setVoucherId(voucherId);
        order.setStatus(1);
        save(order);
        orderDelayedQueue.offer(orderId, orderTimeoutSeconds, TimeUnit.SECONDS);
        return Result.ok(String.valueOf(orderId));
    }

    private class VoucherOrderHandler implements Runnable {
        @Override
        public void run() {
            while (running) {
                try {
                    List<MapRecord<String, Object, Object>> list = stringRedisTemplate.opsForStream().read(
                            Consumer.from(STREAM_GROUP, STREAM_CONSUMER),
                            StreamReadOptions.empty().count(1).block(Duration.ofSeconds(2)),
                            StreamOffset.create(STREAM_ORDERS_KEY, ReadOffset.lastConsumed())
                    );
                    if (list == null || list.isEmpty()) {
                        continue;
                    }
                    MapRecord<String, Object, Object> record = list.get(0);
                    Map<Object, Object> values = record.getValue();
                    VoucherOrder voucherOrder = BeanUtil.fillBeanWithMap(values, new VoucherOrder(), true);
                    handleVoucherOrder(voucherOrder);
                    stringRedisTemplate.opsForStream().acknowledge(STREAM_ORDERS_KEY, STREAM_GROUP, record.getId());
                } catch (Exception e) {
                    if (!running) {
                        break;
                    }
                    log.error("处理 Stream 秒杀订单异常，转入 pending-list 补偿", e);
                    handlePendingList();
                }
            }
        }

        private void handlePendingList() {
            while (running) {
                try {
                    List<MapRecord<String, Object, Object>> list = stringRedisTemplate.opsForStream().read(
                            Consumer.from(STREAM_GROUP, STREAM_CONSUMER),
                            StreamReadOptions.empty().count(1),
                            StreamOffset.create(STREAM_ORDERS_KEY, ReadOffset.from("0"))
                    );
                    if (list == null || list.isEmpty()) {
                        break;
                    }
                    MapRecord<String, Object, Object> record = list.get(0);
                    Map<Object, Object> values = record.getValue();
                    VoucherOrder voucherOrder = BeanUtil.fillBeanWithMap(values, new VoucherOrder(), true);
                    handleVoucherOrder(voucherOrder);
                    stringRedisTemplate.opsForStream().acknowledge(STREAM_ORDERS_KEY, STREAM_GROUP, record.getId());
                } catch (Exception e) {
                    log.error("处理 pending-list 订单异常", e);
                    try {
                        Thread.sleep(200);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
        }
    }

    /**
     * 监听 Redisson 延迟队列：到期检查订单是否仍未支付，超时则自动关单并回滚库存
     */
    private class OrderTimeoutHandler implements Runnable {
        @Override
        public void run() {
            while (running) {
                try {
                    Long orderId = orderBlockingDeque.take();
                    proxy.cancelTimeoutOrder(orderId);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                } catch (Exception e) {
                    if (!running) {
                        break;
                    }
                    log.error("处理超时未支付订单异常", e);
                }
            }
        }
    }

    private void handleVoucherOrder(VoucherOrder voucherOrder) {
        Long userId = voucherOrder.getUserId();
        RLock lock = redissonClient.getLock("lock:order:" + userId);
        if (!lock.tryLock()) {
            log.warn("不允许重复下单，userId={}", userId);
            return;
        }
        try {
            proxy.createVoucherOrder(voucherOrder);
        } finally {
            if (lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    @Override
    @Transactional
    public void createVoucherOrder(VoucherOrder voucherOrder) {
        Long userId = voucherOrder.getUserId();
        Long voucherId = voucherOrder.getVoucherId();

        Long count = query()
                .eq("user_id", userId)
                .eq("voucher_id", voucherId)
                .ne("status", 4)
                .count();
        if (count != null && count > 0) {
            log.warn("用户已购买过该秒杀券，userId={}, voucherId={}", userId, voucherId);
            return;
        }

        boolean success = venueVoucherService.update()
                .setSql("stock = stock - 1")
                .eq("id", voucherId)
                .gt("stock", 0)
                .update();
        if (!success) {
            log.warn("数据库扣减库存失败，库存不足，voucherId={}", voucherId);
            return;
        }

        voucherOrder.setStatus(1);
        save(voucherOrder);

        // 投递超时自动关单延迟消息
        orderDelayedQueue.offer(voucherOrder.getId(), orderTimeoutSeconds, TimeUnit.SECONDS);
        log.info("异步秒杀订单落库成功，orderId={}，已投递 {} 秒超时关单任务",
                voucherOrder.getId(), orderTimeoutSeconds);
    }

    @Override
    @Transactional
    public Result payOrder(Long orderId) {
        Long userId = UserHolder.getUser().getId();
        RLock lock = redissonClient.getLock("lock:order:pay:" + orderId);
        boolean locked = false;
        try {
            locked = lock.tryLock(3, TimeUnit.SECONDS);
            if (!locked) {
                return Result.fail("订单正在处理中，请稍后重试");
            }
            VoucherOrder order = getById(orderId);
            if (order == null || !order.getUserId().equals(userId)) {
                return Result.fail("订单不存在！");
            }
            if (!Integer.valueOf(1).equals(order.getStatus())) {
                return Result.fail("当前订单状态不可支付（已支付或已取消）");
            }
            boolean updated = update()
                    .set("status", 2)
                    .set("pay_time", LocalDateTime.now())
                    .eq("id", orderId)
                    .eq("status", 1)
                    .update();
            if (!updated) {
                return Result.fail("支付失败，订单状态已变更");
            }
            log.info("模拟支付成功，orderId={}, userId={}", orderId, userId);
            return Result.ok("支付成功");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Result.fail("支付被中断");
        } finally {
            if (locked && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    @Override
    @Transactional
    public void cancelTimeoutOrder(Long orderId) {
        RLock lock = redissonClient.getLock("lock:order:pay:" + orderId);
        boolean locked = false;
        try {
            locked = lock.tryLock(3, TimeUnit.SECONDS);
            if (!locked) {
                return;
            }
            VoucherOrder order = getById(orderId);
            if (order == null || !Integer.valueOf(1).equals(order.getStatus())) {
                // 已支付或已取消，无需处理
                return;
            }
            // 1. 乐观更新订单状态为 4-已取消
            boolean cancelled = update()
                    .set("status", 4)
                    .eq("id", orderId)
                    .eq("status", 1)
                    .update();
            if (!cancelled) {
                return;
            }
            // 2. 如果是秒杀券，回滚 MySQL 与 Redis 库存及一人一单资格
            VenueVoucher voucher = venueVoucherService.getById(order.getVoucherId());
            if (voucher != null && Integer.valueOf(1).equals(voucher.getType())) {
                venueVoucherService.update()
                        .setSql("stock = stock + 1")
                        .eq("id", order.getVoucherId())
                        .update();
                stringRedisTemplate.opsForValue().increment(RedisConstants.SECKILL_STOCK_KEY + order.getVoucherId());
                stringRedisTemplate.opsForSet().remove(
                        RedisConstants.SECKILL_ORDER_KEY + order.getVoucherId(),
                        order.getUserId().toString()
                );
            }
            log.info("订单超时未支付已自动关单并回滚库存，orderId={}, voucherId={}, userId={}",
                    orderId, order.getVoucherId(), order.getUserId());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            if (locked && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    @Override
    public Result queryOrderById(Long orderId) {
        Long userId = UserHolder.getUser().getId();
        VoucherOrder order = getById(orderId);
        if (order == null || !order.getUserId().equals(userId)) {
            return Result.fail("订单不存在！");
        }
        return Result.ok(order);
    }

    @Override
    public Result queryMyOrders() {
        Long userId = UserHolder.getUser().getId();
        List<VoucherOrder> list = query()
                .eq("user_id", userId)
                .orderByDesc("create_time")
                .list();
        return Result.ok(list);
    }

    @Override
    public Result deleteCancelledOrder(Long orderId) {
        Long userId = UserHolder.getUser().getId();
        VoucherOrder order = getById(orderId);
        if (order == null || !order.getUserId().equals(userId)) {
            return Result.fail("订单不存在！");
        }
        if (!Integer.valueOf(4).equals(order.getStatus())) {
            return Result.fail("仅支持删除已超时取消的订单");
        }
        removeById(orderId);
        return Result.ok("删除成功");
    }
}
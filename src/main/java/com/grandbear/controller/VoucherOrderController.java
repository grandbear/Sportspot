package com.grandbear.controller;

import com.grandbear.annotation.RateLimit;
import com.grandbear.common.Result;
import com.grandbear.service.IVoucherOrderService;
import io.swagger.annotations.Api;
import io.swagger.annotations.ApiOperation;
import org.springframework.web.bind.annotation.*;

import javax.annotation.Resource;

@Api(tags = "秒杀订单模块")
@RestController
@RequestMapping("/voucher-order")
public class VoucherOrderController {

    @Resource
    private IVoucherOrderService voucherOrderService;

    @ApiOperation("秒杀抢购限量场地券")
    @RateLimit(key = "seckill", time = 10, count = 5, limitType = RateLimit.LimitType.USER_ID)
    @PostMapping("/seckill/{id}")
    public Result seckillVoucher(@PathVariable("id") Long voucherId) {
        return voucherOrderService.seckillVoucher(voucherId);
    }

    @ApiOperation("购买场馆套餐/优惠券（常规套餐直购，特价券走秒杀）")
    @RateLimit(key = "buy", time = 10, count = 10, limitType = RateLimit.LimitType.USER_ID)
    @PostMapping("/buy/{id}")
    public Result buyVoucher(@PathVariable("id") Long voucherId) {
        return voucherOrderService.buyVoucher(voucherId);
    }

    @ApiOperation("模拟支付秒杀订单")
    @PostMapping("/pay/{id}")
    public Result payOrder(@PathVariable("id") Long orderId) {
        return voucherOrderService.payOrder(orderId);
    }

    @ApiOperation("查询订单详情与状态")
    @GetMapping("/{id}")
    public Result queryOrderById(@PathVariable("id") Long orderId) {
        return voucherOrderService.queryOrderById(orderId);
    }

    @ApiOperation("查询当前登录用户的全部订单")
    @GetMapping("/my")
    public Result queryMyOrders() {
        return voucherOrderService.queryMyOrders();
    }

    @ApiOperation("删除已超时取消的订单")
    @DeleteMapping("/{id}")
    public Result deleteCancelledOrder(@PathVariable("id") Long orderId) {
        return voucherOrderService.deleteCancelledOrder(orderId);
    }
}
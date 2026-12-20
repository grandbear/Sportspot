package com.grandbear.controller;

import com.grandbear.common.Result;
import com.grandbear.entity.VenueVoucher;
import com.grandbear.service.IVenueVoucherService;
import io.swagger.annotations.Api;
import io.swagger.annotations.ApiOperation;
import org.springframework.web.bind.annotation.*;

import javax.annotation.Resource;

@Api(tags = "场地特惠券模块")
@RestController
@RequestMapping("/voucher")
public class VenueVoucherController {

    @Resource
    private IVenueVoucherService venueVoucherService;

    @ApiOperation("新增普通场地券")
    @PostMapping
    public Result addVoucher(@RequestBody VenueVoucher voucher) {
        voucher.setType(0);
        venueVoucherService.save(voucher);
        return Result.ok(voucher.getId());
    }

    @ApiOperation("新增限量秒杀场地券（同步预热库存到Redis）")
    @PostMapping("/seckill")
    public Result addSeckillVoucher(@RequestBody VenueVoucher voucher) {
        return venueVoucherService.addSeckillVoucher(voucher);
    }

    @ApiOperation("查询指定场馆的可用优惠券列表")
    @GetMapping("/list/{venueId}")
    public Result queryVoucherOfVenue(@PathVariable("venueId") Long venueId) {
        return venueVoucherService.queryVoucherOfVenue(venueId);
    }

    @ApiOperation("查询商城附近5公里特惠券（支持按运动分类与套餐类型筛选）")
    @GetMapping("/mall")
    public Result queryMallVouchers(
            @RequestParam(value = "categoryId", required = false) Long categoryId,
            @RequestParam(value = "type", required = false) Integer type,
            @RequestParam(value = "x", required = false) Double x,
            @RequestParam(value = "y", required = false) Double y) {
        return venueVoucherService.queryMallVouchers(categoryId, type, x, y);
    }
}
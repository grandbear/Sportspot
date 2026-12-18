package com.grandbear.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.grandbear.common.Result;
import com.grandbear.entity.VoucherOrder;

public interface IVoucherOrderService extends IService<VoucherOrder> {
    Result seckillVoucher(Long voucherId);

    Result buyVoucher(Long voucherId);

    void createVoucherOrder(VoucherOrder voucherOrder);

    Result payOrder(Long orderId);

    void cancelTimeoutOrder(Long orderId);

    Result queryOrderById(Long orderId);

    Result queryMyOrders();

    Result deleteCancelledOrder(Long orderId);
}
package com.grandbear.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.grandbear.common.Result;
import com.grandbear.entity.VenueVoucher;

public interface IVenueVoucherService extends IService<VenueVoucher> {
    Result addSeckillVoucher(VenueVoucher voucher);

    Result queryVoucherOfVenue(Long venueId);

    Result queryMallVouchers(Long categoryId, Integer type, Double x, Double y);
}
package com.grandbear.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.grandbear.common.Result;
import com.grandbear.entity.SportCategory;
import com.grandbear.entity.SportVenue;
import com.grandbear.entity.VenueVoucher;
import com.grandbear.mapper.SportCategoryMapper;
import com.grandbear.mapper.SportVenueMapper;
import com.grandbear.mapper.VenueVoucherMapper;
import com.grandbear.service.IVenueVoucherService;
import com.grandbear.utils.RedisConstants;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class VenueVoucherServiceImpl extends ServiceImpl<VenueVoucherMapper, VenueVoucher>
        implements IVenueVoucherService {

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    @Resource
    private SportVenueMapper sportVenueMapper;

    @Resource
    private SportCategoryMapper sportCategoryMapper;

    @Override
    @Transactional
    public Result addSeckillVoucher(VenueVoucher voucher) {
        if (voucher.getVenueId() == null || voucher.getStock() == null || voucher.getStock() <= 0) {
            return Result.fail("场馆ID与秒杀库存不能为空且库存需大于0");
        }
        voucher.setType(1);
        if (voucher.getStatus() == null) {
            voucher.setStatus(1);
        }
        save(voucher);
        // 同步预热秒杀库存到 Redis
        stringRedisTemplate.opsForValue().set(
                RedisConstants.SECKILL_STOCK_KEY + voucher.getId(),
                voucher.getStock().toString()
        );
        return Result.ok(voucher.getId());
    }

    @Override
    public Result queryVoucherOfVenue(Long venueId) {
        List<VenueVoucher> list = query()
                .eq("venue_id", venueId)
                .eq("status", 1)
                .orderByDesc("create_time")
                .list();
        if (list == null || list.isEmpty()) {
            ensureDefaultPackagesForVenue(venueId);
            list = query()
                    .eq("venue_id", venueId)
                    .eq("status", 1)
                    .orderByDesc("create_time")
                    .list();
        }
        return Result.ok(list);
    }

    private void ensureDefaultPackagesForVenue(Long venueId) {
        SportVenue venue = sportVenueMapper.selectById(venueId);
        if (venue == null) {
            return;
        }
        SportCategory cat = venue.getCategoryId() != null ? sportCategoryMapper.selectById(venue.getCategoryId()) : null;
        String catName = cat != null ? cat.getName() : "运动";
        int baseYuan = venue.getAvgPrice() != null && venue.getAvgPrice() > 0 ? venue.getAvgPrice() : 68;
        long normalPay = Math.max(2500L, (long) (baseYuan * 0.6) * 100L);
        long seckillPay = Math.max(1900L, (long) (baseYuan * 0.75) * 100L);
        long actualVal = Math.max(normalPay + 2000L, (long) baseYuan * 100L);

        // 1. 畅销套餐（普通套餐 type=0，不走秒杀链路）
        VenueVoucher p1 = buildPackage(venueId,
                catName + " 畅销单人体验套餐",
                "畅销套餐 · 随时可购",
                "购买后到店出示核销码即可使用，营业时间内通用。",
                normalPay, normalPay, 0, 999);
        save(p1);

        // 2. 特价秒杀（限量秒杀 type=1，走 Lua + Stream 秒杀链路）
        VenueVoucher p2 = buildPackage(venueId,
                catName + " 晚间黄金时段特价秒杀",
                "特价秒杀 · 限量抢购",
                "每人限购 1 份，下单后请在规定时间内完成支付。",
                seckillPay, actualVal, 1, 20);
        save(p2);
        stringRedisTemplate.opsForValue().set(RedisConstants.SECKILL_STOCK_KEY + p2.getId(), "20");
    }

    private VenueVoucher buildPackage(Long venueId, String title, String subTitle, String rules,
                                     Long payValue, Long actualValue, int type, int stock) {
        VenueVoucher v = new VenueVoucher();
        v.setVenueId(venueId);
        v.setTitle(title);
        v.setSubTitle(subTitle);
        v.setRules(rules);
        v.setPayValue(payValue);
        v.setActualValue(actualValue);
        v.setType(type);
        v.setStock(stock);
        v.setBeginTime(LocalDateTime.now().minusDays(1));
        v.setEndTime(LocalDateTime.now().plusMonths(6));
        v.setStatus(1);
        return v;
    }

    @Override
    public Result queryMallVouchers(Long categoryId, Integer type) {
        boolean filterCat = (categoryId != null && categoryId > 0);
        Map<Long, SportVenue> venueMap = Collections.emptyMap();
        Set<Long> filterVenueIds = null;

        if (filterCat) {
            List<SportVenue> catVenues = sportVenueMapper.selectList(
                    new LambdaQueryWrapper<SportVenue>()
                            .select(SportVenue::getId, SportVenue::getName, SportVenue::getCategoryId)
                            .eq(SportVenue::getCategoryId, categoryId)
            );
            if (catVenues == null || catVenues.isEmpty()) {
                return Result.ok(Collections.emptyList());
            }
            venueMap = catVenues.stream().collect(Collectors.toMap(SportVenue::getId, v -> v, (a, b) -> a));
            filterVenueIds = venueMap.keySet();
        }

        List<VenueVoucher> list = query()
                .eq("status", 1)
                .eq(type != null, "type", type)
                .in(filterVenueIds != null, "venue_id", filterVenueIds)
                .orderByDesc("create_time")
                .last("LIMIT 20")
                .list();
        if (list == null || list.isEmpty()) {
            return Result.ok(Collections.emptyList());
        }

        if (!filterCat) {
            Set<Long> venueIds = list.stream().map(VenueVoucher::getVenueId).collect(Collectors.toSet());
            venueMap = sportVenueMapper.selectBatchIds(venueIds).stream()
                    .collect(Collectors.toMap(SportVenue::getId, v -> v, (a, b) -> a));
        }

        for (VenueVoucher v : list) {
            SportVenue venue = venueMap.get(v.getVenueId());
            v.setVenueName(venue != null ? venue.getName() : "精选运动场馆");
            v.setCategoryId(venue != null ? venue.getCategoryId() : null);
        }
        return Result.ok(list);
    }
}
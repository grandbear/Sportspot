package com.grandbear.service.impl;

import cn.hutool.core.util.RandomUtil;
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
import org.springframework.data.geo.Distance;
import org.springframework.data.geo.GeoResult;
import org.springframework.data.geo.GeoResults;
import org.springframework.data.redis.connection.RedisGeoCommands;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.domain.geo.GeoReference;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.time.LocalDateTime;
import java.util.*;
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

        // 1. 畅销套餐（普通套餐 type=0，每家店 1-2 个）
        VenueVoucher p1 = buildPackage(venueId,
                catName + " 畅销单人体验套餐",
                "畅销套餐 · 随时可购",
                "购买后到店出示核销码即可使用，营业时间内通用。",
                normalPay, normalPay, 0, 999);
        save(p1);

        if (RandomUtil.randomBoolean()) {
            VenueVoucher pExtra = buildPackage(venueId,
                    catName + " 双人同行超值套餐",
                    "畅销套餐 · 结伴更划算",
                    "支持2人同时入场核销，营业时间内通用。",
                    Math.max(3900L, normalPay * 2 - 1000L), normalPay * 2, 0, 999);
            save(pExtra);
        }

        // 2. 特价秒杀（限量秒杀 type=1，平均每 5 家店 1 张）
        if (RandomUtil.randomInt(5) == 0) {
            VenueVoucher p2 = buildPackage(venueId,
                    catName + " 晚间黄金时段特价秒杀",
                    "特价秒杀 · 限量抢购",
                    "每人限购 1 份，下单后请在规定时间内完成支付。",
                    seckillPay, actualVal, 1, 20);
            save(p2);
            stringRedisTemplate.opsForValue().set(RedisConstants.SECKILL_STOCK_KEY + p2.getId(), "20");
        }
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
    public Result queryMallVouchers(Long categoryId, Integer type, Double x, Double y) {
        boolean filterCat = (categoryId != null && categoryId > 0);
        Map<Long, SportVenue> venueMap = new HashMap<>();
        Map<Long, Double> distanceMap = new HashMap<>();
        Set<Long> filterVenueIds = null;

        // 传入坐标时，只查询附近 5 公里（5000 米）内场馆的全部优惠券
        if (x != null && y != null) {
            String geoKey = RedisConstants.VENUE_GEO_KEY + (filterCat ? categoryId : "all");
            GeoResults<RedisGeoCommands.GeoLocation<String>> geoResults = stringRedisTemplate.opsForGeo().search(
                    geoKey,
                    GeoReference.fromCoordinate(x, y),
                    new Distance(5000),
                    RedisGeoCommands.GeoSearchCommandArgs.newGeoSearchArgs()
                            .includeDistance()
                            .sortAscending()
                            .limit(100)
            );
            if (geoResults == null || geoResults.getContent().isEmpty()) {
                return Result.ok(Collections.emptyList());
            }
            List<Long> nearbyIds = new ArrayList<>();
            for (GeoResult<RedisGeoCommands.GeoLocation<String>> gr : geoResults.getContent()) {
                Long vid = Long.valueOf(gr.getContent().getName());
                nearbyIds.add(vid);
                distanceMap.put(vid, gr.getDistance().getValue());
            }
            List<SportVenue> nearbyVenues = sportVenueMapper.selectBatchIds(nearbyIds);
            if (nearbyVenues == null || nearbyVenues.isEmpty()) {
                return Result.ok(Collections.emptyList());
            }
            for (SportVenue v : nearbyVenues) {
                venueMap.put(v.getId(), v);
            }
            filterVenueIds = venueMap.keySet();
        } else if (filterCat) {
            List<SportVenue> catVenues = sportVenueMapper.selectList(
                    new LambdaQueryWrapper<SportVenue>()
                            .select(SportVenue::getId, SportVenue::getName, SportVenue::getCategoryId)
                            .eq(SportVenue::getCategoryId, categoryId)
            );
            if (catVenues == null || catVenues.isEmpty()) {
                return Result.ok(Collections.emptyList());
            }
            for (SportVenue v : catVenues) {
                venueMap.put(v.getId(), v);
            }
            filterVenueIds = venueMap.keySet();
        }

        List<VenueVoucher> list = query()
                .eq("status", 1)
                .eq(type != null, "type", type)
                .in(filterVenueIds != null, "venue_id", filterVenueIds)
                .orderByDesc("create_time")
                .last(x == null || y == null, "LIMIT 20")
                .list();
        if (list == null || list.isEmpty()) {
            return Result.ok(Collections.emptyList());
        }

        if (venueMap.isEmpty()) {
            Set<Long> venueIds = list.stream().map(VenueVoucher::getVenueId).collect(Collectors.toSet());
            for (SportVenue v : sportVenueMapper.selectBatchIds(venueIds)) {
                venueMap.put(v.getId(), v);
            }
        }

        for (VenueVoucher v : list) {
            SportVenue venue = venueMap.get(v.getVenueId());
            v.setVenueName(venue != null ? venue.getName() : "精选运动场馆");
            v.setCategoryId(venue != null ? venue.getCategoryId() : null);
            v.setDistance(distanceMap.get(v.getVenueId()));
        }
        if (!distanceMap.isEmpty()) {
            list.sort(Comparator.comparingDouble(v -> v.getDistance() != null ? v.getDistance() : Double.MAX_VALUE));
        }
        return Result.ok(list);
    }
}
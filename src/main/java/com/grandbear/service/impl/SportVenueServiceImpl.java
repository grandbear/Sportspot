package com.grandbear.service.impl;

import cn.hutool.core.util.RandomUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.http.HttpUtil;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.grandbear.common.Result;
import com.grandbear.entity.SportCategory;
import com.grandbear.entity.SportVenue;
import com.grandbear.entity.VenueVoucher;
import com.grandbear.mapper.SportVenueMapper;
import com.grandbear.mapper.VenueVoucherMapper;
import com.grandbear.service.ISportCategoryService;
import com.grandbear.service.ISportVenueService;
import com.grandbear.utils.CacheClient;
import com.grandbear.utils.RedisConstants;
import com.grandbear.utils.SystemConstants;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RBloomFilter;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.data.geo.Distance;
import org.springframework.data.geo.GeoResult;
import org.springframework.data.geo.GeoResults;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.connection.RedisGeoCommands;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.domain.geo.GeoReference;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.TimeUnit;

@Slf4j
@Service
public class SportVenueServiceImpl extends ServiceImpl<SportVenueMapper, SportVenue>
        implements ISportVenueService, CommandLineRunner {

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    @Resource
    private RedissonClient redissonClient;

    @Resource
    private CacheClient cacheClient;

    @Resource
    private ISportCategoryService categoryService;

    @Resource
    private VenueVoucherMapper venueVoucherMapper;

    @Value("${amap.key:}")
    private String amapKey;

    private RBloomFilter<Long> venueBloomFilter;

    private static final int TARGET_NEARBY_COUNT = 20;
    private static final String GEO_ALL_KEY = RedisConstants.VENUE_GEO_KEY + "all";

    private RBloomFilter<Long> getInitializedBloomFilter() {
        if (venueBloomFilter == null) {
            venueBloomFilter = redissonClient.getBloomFilter(RedisConstants.BLOOM_VENUE_KEY);
        }
        if (!venueBloomFilter.isExists()) {
            venueBloomFilter.tryInit(10000L, 0.01);
        }
        return venueBloomFilter;
    }

    @Override
    public void run(String... args) {
        RBloomFilter<Long> bloomFilter = getInitializedBloomFilter();

        List<SportVenue> list = list();
        if (list == null || list.isEmpty()) {
            log.info("布隆过滤器初始化完成，当前暂无存量场馆数据");
            return;
        }
        Map<Long, List<RedisGeoCommands.GeoLocation<String>>> geoMap = new HashMap<>();
        List<RedisGeoCommands.GeoLocation<String>> allLocations = new ArrayList<>(list.size());
        for (SportVenue venue : list) {
            bloomFilter.add(venue.getId());
            RedisGeoCommands.GeoLocation<String> loc = new RedisGeoCommands.GeoLocation<>(
                    venue.getId().toString(),
                    new Point(venue.getX(), venue.getY())
            );
            geoMap.computeIfAbsent(venue.getCategoryId(), k -> new ArrayList<>()).add(loc);
            allLocations.add(loc);
        }
        geoMap.forEach((catId, locations) ->
                stringRedisTemplate.opsForGeo().add(RedisConstants.VENUE_GEO_KEY + catId, locations));
        if (!allLocations.isEmpty()) {
            stringRedisTemplate.opsForGeo().add(GEO_ALL_KEY, allLocations);
        }
        log.info("布隆过滤器与 Redis GEO 预热完成，共加载场馆 {} 家", list.size());
    }

    @Override
    public Result queryById(Long id) {
        if (!getInitializedBloomFilter().contains(id)) {
            return Result.fail("场馆不存在！");
        }
        SportVenue venue = cacheClient.queryWithLogicalExpire(
                RedisConstants.CACHE_VENUE_KEY,
                id,
                SportVenue.class,
                this::getById,
                RedisConstants.CACHE_VENUE_TTL,
                TimeUnit.MINUTES
        );
        if (venue == null) {
            return Result.fail("场馆不存在！");
        }
        return Result.ok(venue);
    }

    @Override
    @Transactional
    public Result updateVenue(SportVenue venue) {
        if (venue.getId() == null) {
            return Result.fail("场馆ID不能为空");
        }
        updateById(venue);
        stringRedisTemplate.delete(RedisConstants.CACHE_VENUE_KEY + venue.getId());
        return Result.ok();
    }

    @Override
    public Result saveVenue(SportVenue venue) {
        save(venue);
        getInitializedBloomFilter().add(venue.getId());
        if (venue.getCategoryId() != null && venue.getX() != null && venue.getY() != null) {
            Point point = new Point(venue.getX(), venue.getY());
            stringRedisTemplate.opsForGeo().add(
                    RedisConstants.VENUE_GEO_KEY + venue.getCategoryId(),
                    point,
                    venue.getId().toString()
            );
            stringRedisTemplate.opsForGeo().add(GEO_ALL_KEY, point, venue.getId().toString());
        }
        return Result.ok(venue.getId());
    }

    @Override
    public Result queryNearbyVenues(Long categoryId, Integer current, Double x, Double y, Boolean forceSync) {
        boolean isAll = (categoryId == null || categoryId <= 0);
        if (x == null || y == null) {
            Page<SportVenue> page = query()
                    .eq(!isAll, "category_id", categoryId)
                    .page(new Page<>(current, SystemConstants.DEFAULT_PAGE_SIZE));
            return Result.ok(page.getRecords());
        }

        // 若数据库已被人为清空，自动清理 Redis 残留的 GEO / 防抖标记，确保能重新从高德拉取
        if (current == 1 && count() == 0) {
            clearVenueRedisCache();
        }

        String key = isAll ? GEO_ALL_KEY : (RedisConstants.VENUE_GEO_KEY + categoryId);

        // 每次定位查询第 1 页时，按“分类 + 坐标网格(约1km)”防抖；切换地址传 forceSync=true 时强制触发一次同步
        if (current == 1) {
            if (isAll) {
                List<SportCategory> allCategories = categoryService.list();
                for (SportCategory cat : allCategories) {
                    syncCategoryIfNeeded(cat.getId(), x, y, RedisConstants.VENUE_GEO_KEY + cat.getId(), Boolean.TRUE.equals(forceSync));
                }
            } else {
                syncCategoryIfNeeded(categoryId, x, y, key, Boolean.TRUE.equals(forceSync));
            }
        }

        int searchLimit = isAll ? 100 : TARGET_NEARBY_COUNT;
        GeoResults<RedisGeoCommands.GeoLocation<String>> checkResults = searchGeo(key, x, y, searchLimit);
        if (checkResults == null) {
            return Result.ok(Collections.emptyList());
        }
        List<GeoResult<RedisGeoCommands.GeoLocation<String>>> fullList = checkResults.getContent();
        int from = (current - 1) * SystemConstants.DEFAULT_PAGE_SIZE;
        int end = current * SystemConstants.DEFAULT_PAGE_SIZE;
        if (fullList.size() <= from) {
            return Result.ok(Collections.emptyList());
        }

        List<GeoResult<RedisGeoCommands.GeoLocation<String>>> pageSlice =
                fullList.subList(from, Math.min(end, fullList.size()));

        List<Long> ids = new ArrayList<>(pageSlice.size());
        Map<String, Distance> distanceMap = new HashMap<>(pageSlice.size());
        for (GeoResult<RedisGeoCommands.GeoLocation<String>> result : pageSlice) {
            String idStr = result.getContent().getName();
            ids.add(Long.valueOf(idStr));
            distanceMap.put(idStr, result.getDistance());
        }

        String idStr = StrUtil.join(",", ids);
        List<SportVenue> venues = query().in("id", ids)
                .last("ORDER BY FIELD(id," + idStr + ")")
                .list();
        for (SportVenue venue : venues) {
            venue.setDistance(distanceMap.get(venue.getId().toString()).getValue());
        }
        return Result.ok(venues, (long) fullList.size());
    }

    @Override
    public Result searchLocalVenues(String keyword, Integer current) {
        if (StrUtil.isBlank(keyword)) {
            return Result.ok(Collections.emptyList(), 0L);
        }
        String kw = keyword.trim();
        // 先匹配运动分类名
        List<Long> matchedCatIds = new ArrayList<>();
        for (SportCategory cat : categoryService.list()) {
            if (cat.getName() != null && cat.getName().contains(kw)) {
                matchedCatIds.add(cat.getId());
            }
        }
        // 仅查询本地 sport_venue 表，不调用高德接口
        LambdaQueryWrapper<SportVenue> wrapper = new LambdaQueryWrapper<>();
        wrapper.and(w -> {
            w.like(SportVenue::getName, kw)
                    .or().like(SportVenue::getArea, kw)
                    .or().like(SportVenue::getAddress, kw);
            if (!matchedCatIds.isEmpty()) {
                w.or().in(SportVenue::getCategoryId, matchedCatIds);
            }
        }).orderByDesc(SportVenue::getSold);

        Page<SportVenue> page = page(new Page<>(current, SystemConstants.DEFAULT_PAGE_SIZE), wrapper);
        return Result.ok(page.getRecords(), page.getTotal());
    }

    private void syncCategoryIfNeeded(Long categoryId, Double x, Double y, String geoKey, boolean forceSync) {
        String syncKey = String.format("%s%d:%.2f:%.2f", RedisConstants.VENUE_SYNC_KEY, categoryId, x, y);
        if (forceSync) {
            stringRedisTemplate.delete(syncKey);
        }
        Boolean needSync = stringRedisTemplate.opsForValue()
                .setIfAbsent(syncKey, "1", RedisConstants.VENUE_SYNC_TTL, TimeUnit.MINUTES);
        if (Boolean.TRUE.equals(needSync)) {
            int synced = syncFromAmap(categoryId, x, y);
            if (synced == 0 && searchGeo(geoKey, x, y, 1) == null) {
                stringRedisTemplate.delete(syncKey);
            }
        }
    }

    private void clearVenueRedisCache() {
        Set<String> geoKeys = stringRedisTemplate.keys(RedisConstants.VENUE_GEO_KEY + "*");
        if (geoKeys != null && !geoKeys.isEmpty()) {
            stringRedisTemplate.delete(geoKeys);
        }
        Set<String> syncKeys = stringRedisTemplate.keys(RedisConstants.VENUE_SYNC_KEY + "*");
        if (syncKeys != null && !syncKeys.isEmpty()) {
            stringRedisTemplate.delete(syncKeys);
        }
        Set<String> cacheKeys = stringRedisTemplate.keys(RedisConstants.CACHE_VENUE_KEY + "*");
        if (cacheKeys != null && !cacheKeys.isEmpty()) {
            stringRedisTemplate.delete(cacheKeys);
        }
        stringRedisTemplate.delete(RedisConstants.BLOOM_VENUE_KEY);
        venueBloomFilter = null;
        log.info("检测到本地场馆表为空，已自动清理 Redis 残留缓存以便重新拉取");
    }

    private GeoResults<RedisGeoCommands.GeoLocation<String>> searchGeo(String key, Double x, Double y, int limit) {
        return stringRedisTemplate.opsForGeo().search(
                key,
                GeoReference.fromCoordinate(x, y),
                new Distance(30000),
                RedisGeoCommands.GeoSearchCommandArgs.newGeoSearchArgs()
                        .includeDistance()
                        .sortAscending()
                        .limit(limit)
        );
    }

    /**
     * 以当前传入的 (x, y) 为圆心，按距离由近到远拉取高德真实场馆（含真实店铺照片），直到过滤后命中 20 家或 30km 内无更多数据
     */
    @Override
    public int syncFromAmap(Long categoryId, Double x, Double y) {
        if (StrUtil.isBlank(amapKey) || amapKey.contains("你的")) {
            log.warn("未配置有效的高德地图 amap.key，跳过真实场馆自动拉取");
            return 0;
        }
        boolean isAll = (categoryId == null || categoryId <= 0);
        SportCategory category = isAll ? null : categoryService.getById(categoryId);
        if (!isAll && category == null) {
            return 0;
        }
        List<SportCategory> allCategories = isAll ? categoryService.list() : Collections.emptyList();

        RBloomFilter<Long> bloomFilter = getInitializedBloomFilter();
        String key = isAll ? GEO_ALL_KEY : (RedisConstants.VENUE_GEO_KEY + categoryId);
        List<String> keywords = isAll ? Collections.emptyList() : buildMatchKeywords(category.getName());

        int matchedCount = 0; // 本次围绕新坐标匹配到的有效场馆数（含已入库和新增）
        int addedCount = 0;   // 本次新写入数据库的场馆数
        int pageSize = 25;
        int maxPages = 4;
        List<RedisGeoCommands.GeoLocation<String>> locations = new ArrayList<>();

        for (int page = 1; page <= maxPages && matchedCount < TARGET_NEARBY_COUNT; page++) {
            if (page > 1) {
                try {
                    Thread.sleep(350);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            // extensions=all 用于拉取真实店铺图片 photos；全部分类时使用高德“运动场馆”POI分类码 080100
            String url = isAll
                    ? String.format(
                    "https://restapi.amap.com/v3/place/around?key=%s&location=%s,%s&types=080100&radius=30000&offset=%d&page=%d&extensions=all",
                    amapKey, x, y, pageSize, page)
                    : String.format(
                    "https://restapi.amap.com/v3/place/around?key=%s&location=%s,%s&keywords=%s&radius=30000&offset=%d&page=%d&extensions=all",
                    amapKey, x, y, cn.hutool.core.util.URLUtil.encode(category.getName()), pageSize, page);
            String resp = HttpUtil.get(url, 3000);
            JSONObject json = JSONUtil.parseObj(resp);
            if (!"1".equals(json.getStr("status"))) {
                log.error("高德 API 调用失败：{}", resp);
                break;
            }
            JSONArray pois = json.getJSONArray("pois");
            if (pois == null || pois.isEmpty()) {
                break;
            }

            for (int i = 0; i < pois.size() && matchedCount < TARGET_NEARBY_COUNT; i++) {
                JSONObject poi = pois.getJSONObject(i);
                String amapId = poi.getStr("id");
                String name = poi.getStr("name");
                String location = poi.getStr("location");
                if (StrUtil.isBlank(amapId) || StrUtil.isBlank(name) || StrUtil.isBlank(location) || !location.contains(",")) {
                    continue;
                }
                if (!isAll && !matchesAnyKeyword(name, keywords)) {
                    continue;
                }

                matchedCount++;
                String photoUrl = extractFirstPhotoUrl(poi);

                // 若库里已有该店铺则跳过重复插入，若缺少图片则自动回填真实店铺图
                SportVenue existingVenue = query().eq("amap_id", amapId).one();
                if (existingVenue != null) {
                    if (StrUtil.isBlank(existingVenue.getImages()) && StrUtil.isNotBlank(photoUrl)) {
                        existingVenue.setImages(photoUrl);
                        updateById(existingVenue);
                        stringRedisTemplate.delete(RedisConstants.CACHE_VENUE_KEY + existingVenue.getId());
                    }
                    bloomFilter.add(existingVenue.getId());
                    locations.add(new RedisGeoCommands.GeoLocation<>(
                            existingVenue.getId().toString(),
                            new Point(existingVenue.getX(), existingVenue.getY())
                    ));
                    continue;
                }

                String[] lngLat = location.split(",");
                SportVenue venue = new SportVenue();
                venue.setAmapId(amapId);
                venue.setName(name);
                venue.setCategoryId(isAll ? inferCategoryId(name, allCategories) : categoryId);
                venue.setImages(photoUrl);
                venue.setArea(poi.getStr("adname", ""));
                venue.setAddress(poi.getStr("address", "暂无详细地址"));
                venue.setX(Double.parseDouble(lngLat[0]));
                venue.setY(Double.parseDouble(lngLat[1]));
                venue.setAvgPrice(RandomUtil.randomInt(30, 150));
                venue.setSold(RandomUtil.randomInt(50, 500));
                venue.setScore(RandomUtil.randomInt(42, 50));
                venue.setOpenHours("08:00-22:00");

                save(venue);
                bloomFilter.add(venue.getId());
                locations.add(new RedisGeoCommands.GeoLocation<>(
                        venue.getId().toString(),
                        new Point(venue.getX(), venue.getY())
                ));
                if (addedCount % 3 == 0) {
                    createSimulatedVoucherForVenue(venue);
                }
                addedCount++;
            }

            if (pois.size() < pageSize) {
                break;
            }
        }

        if (!locations.isEmpty()) {
            stringRedisTemplate.opsForGeo().add(key, locations);
            if (!isAll) {
                stringRedisTemplate.opsForGeo().add(GEO_ALL_KEY, locations);
            }
        }
        String catLabel = isAll ? "全部" : category.getName();
        log.info("围绕坐标({},{})同步分类[{}]：匹配最近 {} 家，新增入库 {} 家",
                x, y, catLabel, matchedCount, addedCount);
        return addedCount;
    }

    @Override
    public Result searchCity(String keyword) {
        if (StrUtil.isBlank(keyword)) {
            return Result.fail("请输入城市名称");
        }
        if (StrUtil.isBlank(amapKey) || amapKey.contains("你的")) {
            return Result.fail("未配置高德地图 Key");
        }
        String url = String.format(
                "https://restapi.amap.com/v3/geocode/geo?key=%s&address=%s",
                amapKey, cn.hutool.core.util.URLUtil.encode(keyword.trim())
        );
        String resp = HttpUtil.get(url, 3000);
        JSONObject json = JSONUtil.parseObj(resp);
        if (!"1".equals(json.getStr("status"))) {
            return Result.fail("城市查询失败，请换个关键词试试");
        }
        JSONArray geocodes = json.getJSONArray("geocodes");
        if (geocodes == null || geocodes.isEmpty()) {
            return Result.fail("未找到匹配的城市或地点");
        }
        JSONObject first = geocodes.getJSONObject(0);
        String location = first.getStr("location");
        if (StrUtil.isBlank(location) || !location.contains(",")) {
            return Result.fail("未获取到该城市坐标");
        }
        String[] lngLat = location.split(",");
        String city = first.getStr("city");
        if (StrUtil.isBlank(city) || "[]".equals(city)) {
            city = first.getStr("province", keyword.trim());
        }
        Map<String, Object> result = new HashMap<>();
        result.put("name", city);
        result.put("x", Double.parseDouble(lngLat[0]));
        result.put("y", Double.parseDouble(lngLat[1]));
        return Result.ok(result);
    }

    @Override
    public Result regeoCity(Double x, Double y) {
        if (x == null || y == null || StrUtil.isBlank(amapKey) || amapKey.contains("你的")) {
            return Result.ok(Collections.singletonMap("name", "当前位置"));
        }
        String url = String.format(
                "https://restapi.amap.com/v3/geocode/regeo?key=%s&location=%s,%s",
                amapKey, x, y
        );
        String resp = HttpUtil.get(url, 3000);
        JSONObject json = JSONUtil.parseObj(resp);
        String cityName = "当前位置";
        if ("1".equals(json.getStr("status"))) {
            JSONObject addr = json.getByPath("regeocode.addressComponent", JSONObject.class);
            if (addr != null) {
                String city = addr.getStr("city");
                if (StrUtil.isBlank(city) || "[]".equals(city)) {
                    city = addr.getStr("province");
                }
                if (StrUtil.isNotBlank(city)) {
                    cityName = city;
                }
            }
        }
        return Result.ok(Collections.singletonMap("name", cityName));
    }

    @Override
    public Result locateByIp(String clientIp) {
        if (StrUtil.isBlank(amapKey) || amapKey.contains("你的")) {
            return Result.fail("未配置高德地图 Key");
        }
        String ipKey = StrUtil.isBlank(clientIp) ? "self" : clientIp.trim();
        boolean isLocal = "127.0.0.1".equals(ipKey) || "0:0:0:0:0:0:0:1".equals(ipKey) || "self".equals(ipKey);
        String url = isLocal
                ? String.format("https://restapi.amap.com/v3/ip?key=%s", amapKey)
                : String.format("https://restapi.amap.com/v3/ip?key=%s&ip=%s", amapKey, ipKey);
        String resp = HttpUtil.get(url, 3000);
        JSONObject json = JSONUtil.parseObj(resp);
        if (!"1".equals(json.getStr("status"))) {
            log.warn("高德 IP 定位失败：ip={}, resp={}", ipKey, resp);
            return Result.fail("IP 定位失败，请手动搜索城市");
        }
        String city = json.getStr("city");
        if (StrUtil.isBlank(city) || "[]".equals(city)) {
            city = json.getStr("province");
        }
        String rectangle = json.getStr("rectangle");
        if (StrUtil.isBlank(city) || "[]".equals(city) || StrUtil.isBlank(rectangle) || !rectangle.contains(";")) {
            return Result.fail("未能识别当前所在城市，请手动搜索");
        }
        // rectangle 格式为 "x1,y1;x2,y2"，取中心点作为城市坐标
        String[] corners = rectangle.split(";");
        String[] p1 = corners[0].split(",");
        String[] p2 = corners[1].split(",");
        double centerX = (Double.parseDouble(p1[0]) + Double.parseDouble(p2[0])) / 2.0;
        double centerY = (Double.parseDouble(p1[1]) + Double.parseDouble(p2[1])) / 2.0;

        Map<String, Object> result = new HashMap<>();
        result.put("name", city);
        result.put("x", Math.round(centerX * 10000.0) / 10000.0);
        result.put("y", Math.round(centerY * 10000.0) / 10000.0);
        return Result.ok(result);
    }

    private String extractFirstPhotoUrl(JSONObject poi) {
        JSONArray photos = poi.getJSONArray("photos");
        if (photos == null || photos.isEmpty()) {
            return "";
        }
        for (int i = 0; i < photos.size(); i++) {
            String url = photos.getJSONObject(i).getStr("url");
            if (StrUtil.isNotBlank(url)) {
                return url.replace("http://", "https://");
            }
        }
        return "";
    }

    private Long inferCategoryId(String name, List<SportCategory> allCategories) {
        for (SportCategory c : allCategories) {
            if (matchesAnyKeyword(name, buildMatchKeywords(c.getName()))) {
                return c.getId();
            }
        }
        return allCategories.isEmpty() ? 1L : allCategories.get(0).getId();
    }

    /**
     * 为高德新同步的真实场馆自动生成 1 张虚拟特惠秒杀券并预热库存到 Redis，
     * 保证任意城市/定位的用户都能看到并抢购附近场馆优惠券
     */
    private void createSimulatedVoucherForVenue(SportVenue venue) {
        int baseYuan = venue.getAvgPrice() != null && venue.getAvgPrice() > 0 ? venue.getAvgPrice() : 68;
        long payValue = Math.max(1900L, (long) (baseYuan * 0.7) * 100L);
        long actualValue = (long) baseYuan * 100L;
        int stock = 20;

        VenueVoucher voucher = new VenueVoucher();
        voucher.setVenueId(venue.getId());
        voucher.setTitle("单人畅享特惠体验券");
        voucher.setSubTitle("新客专享 · 限时限量抢购");
        voucher.setRules("营业时间内通用，每人限购1张");
        voucher.setPayValue(payValue);
        voucher.setActualValue(actualValue);
        voucher.setType(1);
        voucher.setStock(stock);
        voucher.setBeginTime(LocalDateTime.now().minusDays(1));
        voucher.setEndTime(LocalDateTime.now().plusMonths(6));
        voucher.setStatus(1);
        venueVoucherMapper.insert(voucher);

        stringRedisTemplate.opsForValue().set(
                RedisConstants.SECKILL_STOCK_KEY + voucher.getId(),
                String.valueOf(stock)
        );
    }

    private List<String> buildMatchKeywords(String categoryName) {
        if ("瑜伽普拉提".equals(categoryName)) {
            return Arrays.asList("瑜伽", "普拉提");
        }
        return Collections.singletonList(categoryName.replaceAll("[馆房场]$", ""));
    }

    private boolean matchesAnyKeyword(String name, List<String> keywords) {
        for (String kw : keywords) {
            if (name.contains(kw)) {
                return true;
            }
        }
        return false;
    }
}
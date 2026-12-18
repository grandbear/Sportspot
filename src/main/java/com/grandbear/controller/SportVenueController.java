package com.grandbear.controller;

import com.grandbear.common.Result;
import com.grandbear.entity.SportVenue;
import com.grandbear.service.ISportVenueService;
import io.swagger.annotations.Api;
import io.swagger.annotations.ApiOperation;
import org.springframework.web.bind.annotation.*;

import javax.annotation.Resource;
import javax.servlet.http.HttpServletRequest;

@Api(tags = "运动场馆与附近发现模块")
@RestController
@RequestMapping("/venue")
public class SportVenueController {

    @Resource
    private ISportVenueService venueService;

    @ApiOperation("根据ID查询场馆详情（布隆过滤器 + 逻辑过期缓存）")
    @GetMapping("/{id}")
    public Result queryVenueById(@PathVariable("id") Long id) {
        return venueService.queryById(id);
    }

    @ApiOperation("新增场馆")
    @PostMapping
    public Result saveVenue(@RequestBody SportVenue venue) {
        return venueService.saveVenue(venue);
    }

    @ApiOperation("修改场馆信息（先更新库再删缓存）")
    @PutMapping
    public Result updateVenue(@RequestBody SportVenue venue) {
        return venueService.updateVenue(venue);
    }

    @ApiOperation("按分类查询附近场馆（categoryId 为空或 0 时查询全部分类，按距离排序）")
    @GetMapping("/nearby")
    public Result queryNearbyVenues(
            @RequestParam(value = "categoryId", required = false) Long categoryId,
            @RequestParam(value = "current", defaultValue = "1") Integer current,
            @RequestParam(value = "x", required = false) Double x,
            @RequestParam(value = "y", required = false) Double y,
            @RequestParam(value = "forceSync", defaultValue = "false") Boolean forceSync) {
        return venueService.queryNearbyVenues(categoryId, current, x, y, forceSync);
    }

    @ApiOperation("按关键词搜索本地场馆（仅查本地库，不触发高德入库）")
    @GetMapping("/search")
    public Result searchLocalVenues(
            @RequestParam(value = "keyword", required = false) String keyword,
            @RequestParam(value = "current", defaultValue = "1") Integer current) {
        return venueService.searchLocalVenues(keyword, current);
    }

    @ApiOperation("根据城市名搜索坐标（高德地理编码）")
    @GetMapping("/city/search")
    public Result searchCity(@RequestParam("keyword") String keyword) {
        return venueService.searchCity(keyword);
    }

    @ApiOperation("根据经纬度反查城市名称（高德逆地理编码）")
    @GetMapping("/city/regeo")
    public Result regeoCity(@RequestParam("x") Double x, @RequestParam("y") Double y) {
        return venueService.regeoCity(x, y);
    }

    @ApiOperation("根据访客 IP 自动定位所在城市（高德 IP 定位）")
    @GetMapping("/city/ip")
    public Result locateByIp(HttpServletRequest request) {
        String ip = request.getHeader("X-Real-IP");
        if (ip == null || ip.isBlank() || "unknown".equalsIgnoreCase(ip)) {
            String xff = request.getHeader("X-Forwarded-For");
            ip = (xff != null && !xff.isBlank()) ? xff.split(",")[0].trim() : request.getRemoteAddr();
        }
        return venueService.locateByIp(ip);
    }
}
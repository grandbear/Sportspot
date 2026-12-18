package com.grandbear.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.grandbear.common.Result;
import com.grandbear.entity.SportVenue;

public interface ISportVenueService extends IService<SportVenue> {
    Result queryById(Long id);
    Result updateVenue(SportVenue venue);
    Result saveVenue(SportVenue venue);
    Result queryNearbyVenues(Long categoryId, Integer current, Double x, Double y, Boolean forceSync);
    Result searchLocalVenues(String keyword, Integer current);
    int syncFromAmap(Long categoryId, Double x, Double y);
    Result searchCity(String keyword);
    Result regeoCity(Double x, Double y);
    Result locateByIp(String clientIp);
}
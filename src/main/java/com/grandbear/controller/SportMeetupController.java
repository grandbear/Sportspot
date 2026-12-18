package com.grandbear.controller;

import com.grandbear.annotation.RateLimit;
import com.grandbear.common.Result;
import com.grandbear.entity.SportMeetup;
import com.grandbear.service.ISportMeetupService;
import io.swagger.annotations.Api;
import io.swagger.annotations.ApiOperation;
import org.springframework.web.bind.annotation.*;

import javax.annotation.Resource;

@Api(tags = "约球拼场模块")
@RestController
@RequestMapping("/meetup")
public class SportMeetupController {

    @Resource
    private ISportMeetupService sportMeetupService;

    @ApiOperation("发起约球拼场")
    @PostMapping
    public Result createMeetup(@RequestBody SportMeetup meetup) {
        return sportMeetupService.createMeetup(meetup);
    }

    @ApiOperation("加入约球拼场（Redisson 分布式锁防并发超员）")
    @RateLimit(key = "meetup:join", time = 10, count = 5, limitType = RateLimit.LimitType.USER_ID)
    @PostMapping("/join/{id}")
    public Result joinMeetup(@PathVariable("id") Long meetupId) {
        return sportMeetupService.joinMeetup(meetupId);
    }

    @ApiOperation("退出约球拼场")
    @DeleteMapping("/quit/{id}")
    public Result quitMeetup(@PathVariable("id") Long meetupId) {
        return sportMeetupService.quitMeetup(meetupId);
    }

    @ApiOperation("查询约球拼场列表")
    @GetMapping("/list")
    public Result queryMeetups(
            @RequestParam(value = "categoryId", required = false) Long categoryId,
            @RequestParam(value = "venueId", required = false) Long venueId,
            @RequestParam(value = "status", required = false) Integer status) {
        return sportMeetupService.queryMeetups(categoryId, venueId, status);
    }
}

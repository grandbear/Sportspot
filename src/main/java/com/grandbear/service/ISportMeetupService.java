package com.grandbear.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.grandbear.common.Result;
import com.grandbear.entity.SportMeetup;

public interface ISportMeetupService extends IService<SportMeetup> {
    Result createMeetup(SportMeetup meetup);

    Result joinMeetup(Long meetupId);

    Result doJoinMeetup(Long meetupId, Long userId);

    Result quitMeetup(Long meetupId);

    Result doQuitMeetup(Long meetupId, Long userId);

    Result queryMeetups(Long categoryId, Long venueId, Integer status);
}
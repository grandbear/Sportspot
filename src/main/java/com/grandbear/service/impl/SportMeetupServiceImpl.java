package com.grandbear.service.impl;

import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.grandbear.common.Result;
import com.grandbear.dto.UserDTO;
import com.grandbear.entity.MeetupMember;
import com.grandbear.entity.SportMeetup;
import com.grandbear.entity.SportVenue;
import com.grandbear.mapper.MeetupMemberMapper;
import com.grandbear.mapper.SportMeetupMapper;
import com.grandbear.mapper.SportVenueMapper;
import com.grandbear.service.ISportMeetupService;
import com.grandbear.utils.UserHolder;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

@Slf4j
@Service
public class SportMeetupServiceImpl extends ServiceImpl<SportMeetupMapper, SportMeetup>
        implements ISportMeetupService {

    @Resource
    private MeetupMemberMapper meetupMemberMapper;

    @Resource
    private SportVenueMapper sportVenueMapper;

    @Resource
    private RedissonClient redissonClient;

    /** 自注入代理：保证锁释放前事务已提交 */
    @Resource
    @Lazy
    private ISportMeetupService proxy;

    @Override
    @Transactional
    public Result createMeetup(SportMeetup meetup) {
        if (meetup.getVenueId() == null || meetup.getCategoryId() == null
                || StrUtil.isBlank(meetup.getTitle()) || meetup.getStartTime() == null) {
            return Result.fail("场馆、运动分类、标题与开始时间不能为空");
        }
        if (meetup.getMaxPeople() == null || meetup.getMaxPeople() < 2) {
            return Result.fail("拼场总人数至少为 2 人");
        }
        Long userId = UserHolder.getUser().getId();
        meetup.setCreatorId(userId);
        meetup.setCurrentPeople(1);
        meetup.setStatus(1);
        save(meetup);

        // 发起人自动加入成员表
        MeetupMember creator = new MeetupMember();
        creator.setMeetupId(meetup.getId());
        creator.setUserId(userId);
        meetupMemberMapper.insert(creator);

        return Result.ok(meetup.getId());
    }

    @Override
    public Result joinMeetup(Long meetupId) {
        Long userId = UserHolder.getUser().getId();
        RLock lock = redissonClient.getLock("lock:meetup:join:" + meetupId);
        boolean locked = false;
        try {
            locked = lock.tryLock(3, TimeUnit.SECONDS);
            if (!locked) {
                return Result.fail("当前报名人数过多，请稍后重试");
            }
            return proxy.doJoinMeetup(meetupId, userId);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Result.fail("加入拼场被中断");
        } finally {
            if (locked && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    @Override
    @Transactional
    public Result doJoinMeetup(Long meetupId, Long userId) {
        SportMeetup meetup = getById(meetupId);
        if (meetup == null) {
            return Result.fail("该拼场活动不存在！");
        }
        if (!Integer.valueOf(1).equals(meetup.getStatus())
                || meetup.getCurrentPeople() >= meetup.getMaxPeople()) {
            return Result.fail("该拼场已满员或已结束！");
        }

        // 1. 校验是否已加入
        Long count = meetupMemberMapper.selectCount(new LambdaQueryWrapper<MeetupMember>()
                .eq(MeetupMember::getMeetupId, meetupId)
                .eq(MeetupMember::getUserId, userId));
        if (count != null && count > 0) {
            return Result.fail("你已经加入该拼场，请勿重复报名！");
        }

        // 2. 乐观锁更新人数，满员则自动切换为 2-已满员
        int nextStatus = (meetup.getCurrentPeople() + 1 >= meetup.getMaxPeople()) ? 2 : 1;
        boolean updated = update()
                .setSql("current_people = current_people + 1")
                .set("status", nextStatus)
                .eq("id", meetupId)
                .eq("status", 1)
                .lt("current_people", meetup.getMaxPeople())
                .update();
        if (!updated) {
            return Result.fail("手慢了，拼场已满员！");
        }

        // 3. 写入成员记录
        MeetupMember member = new MeetupMember();
        member.setMeetupId(meetupId);
        member.setUserId(userId);
        meetupMemberMapper.insert(member);

        log.info("用户 {} 加入拼场 {} 成功，当前人数 {}/{}",
                userId, meetupId, meetup.getCurrentPeople() + 1, meetup.getMaxPeople());
        return Result.ok("加入拼场成功！");
    }

    @Override
    public Result quitMeetup(Long meetupId) {
        Long userId = UserHolder.getUser().getId();
        RLock lock = redissonClient.getLock("lock:meetup:join:" + meetupId);
        boolean locked = false;
        try {
            locked = lock.tryLock(3, TimeUnit.SECONDS);
            if (!locked) {
                return Result.fail("系统繁忙，请稍后重试");
            }
            return proxy.doQuitMeetup(meetupId, userId);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Result.fail("操作被中断");
        } finally {
            if (locked && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    @Override
    @Transactional
    public Result doQuitMeetup(Long meetupId, Long userId) {
        SportMeetup meetup = getById(meetupId);
        if (meetup == null) {
            return Result.fail("该拼场活动不存在！");
        }
        if (meetup.getCreatorId().equals(userId)) {
            return Result.fail("发起人不能直接退出自己发起的拼场");
        }
        int deleted = meetupMemberMapper.delete(new LambdaQueryWrapper<MeetupMember>()
                .eq(MeetupMember::getMeetupId, meetupId)
                .eq(MeetupMember::getUserId, userId));
        if (deleted == 0) {
            return Result.fail("你未加入该拼场");
        }
        // 人数减 1，若原为已满员则重新开放为 1-招募中
        update()
                .setSql("current_people = current_people - 1")
                .set(Integer.valueOf(2).equals(meetup.getStatus()), "status", 1)
                .eq("id", meetupId)
                .gt("current_people", 1)
                .update();
        return Result.ok("已退出拼场");
    }

    @Override
    public Result queryMeetups(Long categoryId, Long venueId, Integer status) {
        List<SportMeetup> list = query()
                .eq(categoryId != null, "category_id", categoryId)
                .eq(venueId != null, "venue_id", venueId)
                .eq(status != null, "status", status)
                .orderByAsc("start_time")
                .list();
        if (list == null || list.isEmpty()) {
            return Result.ok(Collections.emptyList());
        }
        UserDTO user = UserHolder.getUser();
        Set<Long> joinedMeetupIds = Collections.emptySet();
        if (user != null) {
            List<Long> meetupIds = list.stream().map(SportMeetup::getId).collect(Collectors.toList());
            joinedMeetupIds = meetupMemberMapper.selectList(new LambdaQueryWrapper<MeetupMember>()
                            .eq(MeetupMember::getUserId, user.getId())
                            .in(MeetupMember::getMeetupId, meetupIds))
                    .stream()
                    .map(MeetupMember::getMeetupId)
                    .collect(Collectors.toSet());
        }
        List<Long> venueIds = list.stream().map(SportMeetup::getVenueId).distinct().collect(Collectors.toList());
        Map<Long, String> venueNameMap = sportVenueMapper.selectBatchIds(venueIds).stream()
                .collect(Collectors.toMap(SportVenue::getId, SportVenue::getName, (a, b) -> a));
        for (SportMeetup meetup : list) {
            meetup.setJoined(joinedMeetupIds.contains(meetup.getId()));
            meetup.setVenueName(venueNameMap.getOrDefault(meetup.getVenueId(), "精选运动场馆"));
        }
        return Result.ok(list);
    }
}
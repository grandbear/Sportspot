package com.grandbear.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

@Data
@TableName("sport_meetup")
public class SportMeetup implements Serializable {
    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long creatorId;
    private Long venueId;
    private Long categoryId;
    private String title;
    private Integer maxPeople;
    private Integer currentPeople;
    private LocalDateTime startTime;

    /** 1-招募中 2-已满员 3-已结束 */
    private Integer status;

    private LocalDateTime createTime;

    /** 当前登录用户是否已加入（非数据库字段） */
    @TableField(exist = false)
    private Boolean joined;

    /** 场馆名称（非数据库字段） */
    @TableField(exist = false)
    private String venueName;
}
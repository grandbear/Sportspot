package com.grandbear.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

@Data
@TableName("sport_venue")
public class SportVenue implements Serializable {
    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private String amapId;
    private String name;
    private Long categoryId;
    private String images;
    private String area;
    private String address;
    private Double x;
    private Double y;
    private Integer avgPrice;
    private Integer sold;
    private Integer score;
    private String openHours;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;

    /** 距离当前用户坐标的距离（米），非数据库字段 */
    @TableField(exist = false)
    private Double distance;
}
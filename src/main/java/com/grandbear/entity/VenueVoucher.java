package com.grandbear.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

@Data
@TableName("venue_voucher")
public class VenueVoucher implements Serializable {
    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long venueId;

    /** 场馆名称（非数据库字段，用于商城列表展示） */
    @TableField(exist = false)
    private String venueName;

    /** 场馆所属运动分类ID（非数据库字段） */
    @TableField(exist = false)
    private Long categoryId;

    /** 场馆距离当前坐标的距离（米，非数据库字段） */
    @TableField(exist = false)
    private Double distance;
    private String title;
    private String subTitle;
    private String rules;

    /** 支付金额（分） */
    private Long payValue;

    /** 抵扣金额（分） */
    private Long actualValue;

    /** 0-普通券 1-秒杀券 */
    private Integer type;

    /** 秒杀库存 */
    private Integer stock;

    private LocalDateTime beginTime;
    private LocalDateTime endTime;

    /** 1-上架 2-下架 */
    private Integer status;

    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
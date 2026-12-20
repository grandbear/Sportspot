-- SportSpot 数据库初始化脚本（仅包含表结构与基础运动分类数据）
CREATE DATABASE IF NOT EXISTS `sportspot` DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
USE `sportspot`;

SET NAMES utf8mb4;
SET FOREIGN_KEY_CHECKS = 0;

-- 1. 用户表
DROP TABLE IF EXISTS `sys_user`;
CREATE TABLE `sys_user` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `phone` varchar(11) NOT NULL COMMENT '手机号码',
  `password` varchar(128) DEFAULT '' COMMENT '密码',
  `nick_name` varchar(32) DEFAULT '' COMMENT '昵称',
  `icon` varchar(255) DEFAULT '' COMMENT '头像',
  `bio` varchar(128) DEFAULT '' COMMENT '运动宣言',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_phone` (`phone`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='用户表';

-- 2. 运动分类表
DROP TABLE IF EXISTS `sport_category`;
CREATE TABLE `sport_category` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `name` varchar(32) NOT NULL COMMENT '分类名称',
  `icon` varchar(255) DEFAULT '' COMMENT '图标',
  `sort` int unsigned NOT NULL DEFAULT '0' COMMENT '排序',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='运动分类表';

INSERT INTO `sport_category` (`id`, `name`, `icon`, `sort`) VALUES
(1, '健身房', '/icons/fitness.png', 1),
(2, '跑步', '/icons/running.png', 2),
(3, '羽毛球', '/icons/badminton.png', 3),
(4, '乒乓球', '/icons/pingpong.png', 4),
(5, '篮球', '/icons/basketball.png', 5),
(6, '游泳', '/icons/swimming.png', 6),
(7, '网球', '/icons/tennis.png', 7),
(8, '瑜伽普拉提', '/icons/yoga.png', 8);

-- 3. 运动场馆表
DROP TABLE IF EXISTS `sport_venue`;
CREATE TABLE `sport_venue` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `amap_id` varchar(64) DEFAULT NULL COMMENT '高德POI唯一ID',
  `name` varchar(128) NOT NULL COMMENT '场馆名称',
  `category_id` bigint NOT NULL COMMENT '所属运动分类id',
  `images` varchar(1024) DEFAULT '' COMMENT '场馆图片，多张以逗号隔开',
  `area` varchar(64) DEFAULT '' COMMENT '商圈/区域',
  `address` varchar(255) NOT NULL COMMENT '详细地址',
  `x` double NOT NULL COMMENT '经度',
  `y` double NOT NULL COMMENT '纬度',
  `avg_price` int unsigned DEFAULT '0' COMMENT '人均价格（元）',
  `sold` int unsigned DEFAULT '0' COMMENT '累计订单/预约数',
  `score` int unsigned DEFAULT '45' COMMENT '评分（1-50，如45代表4.5分）',
  `open_hours` varchar(64) DEFAULT '09:00-22:00' COMMENT '营业时间',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_amap_id` (`amap_id`),
  KEY `idx_category_id` (`category_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='运动场馆表';

-- 4. 场馆特惠券表
DROP TABLE IF EXISTS `venue_voucher`;
CREATE TABLE `venue_voucher` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `venue_id` bigint NOT NULL COMMENT '场馆id',
  `title` varchar(128) NOT NULL COMMENT '券标题',
  `sub_title` varchar(128) DEFAULT '' COMMENT '副标题',
  `rules` varchar(512) DEFAULT '' COMMENT '使用规则',
  `pay_value` bigint unsigned NOT NULL COMMENT '支付金额（分）',
  `actual_value` bigint unsigned NOT NULL COMMENT '抵扣金额（分）',
  `type` tinyint unsigned NOT NULL DEFAULT '0' COMMENT '0-普通券 1-秒杀券',
  `stock` int DEFAULT '0' COMMENT '秒杀库存',
  `begin_time` datetime DEFAULT NULL COMMENT '秒杀开始时间',
  `end_time` datetime DEFAULT NULL COMMENT '秒杀结束时间',
  `status` tinyint unsigned NOT NULL DEFAULT '1' COMMENT '1-上架 2-下架',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_venue_id` (`venue_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='场馆特惠券表';

-- 5. 抢券订单表
DROP TABLE IF EXISTS `voucher_order`;
CREATE TABLE `voucher_order` (
  `id` bigint NOT NULL COMMENT '订单id（全局唯一ID）',
  `user_id` bigint NOT NULL COMMENT '下单用户id',
  `voucher_id` bigint NOT NULL COMMENT '券id',
  `status` tinyint unsigned NOT NULL DEFAULT '1' COMMENT '1-未支付 2-已支付 3-已核销 4-已取消',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `pay_time` datetime DEFAULT NULL COMMENT '支付时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_user_voucher` (`user_id`,`voucher_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='抢券订单表';

-- 6. 运动组局表
DROP TABLE IF EXISTS `sport_meetup`;
CREATE TABLE `sport_meetup` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `creator_id` bigint NOT NULL COMMENT '发起人id',
  `venue_id` bigint NOT NULL COMMENT '场馆id',
  `category_id` bigint NOT NULL COMMENT '运动分类id',
  `title` varchar(128) NOT NULL COMMENT '拼场标题',
  `max_people` int unsigned NOT NULL COMMENT '总人数上限',
  `current_people` int unsigned NOT NULL DEFAULT '1' COMMENT '当前已加入人数',
  `start_time` datetime NOT NULL COMMENT '活动开始时间',
  `status` tinyint unsigned NOT NULL DEFAULT '1' COMMENT '1-招募中 2-已满员 3-已结束',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='运动组局表';

-- 7. 运动组局成员表
DROP TABLE IF EXISTS `meetup_member`;
CREATE TABLE `meetup_member` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `meetup_id` bigint NOT NULL COMMENT '拼场id',
  `user_id` bigint NOT NULL COMMENT '成员id',
  `join_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_meetup_user` (`meetup_id`,`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='运动组局成员表';

-- 8. 社区动态表（预留扩展）
DROP TABLE IF EXISTS `sport_post`;
CREATE TABLE `sport_post` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `user_id` bigint NOT NULL COMMENT '发布用户id',
  `venue_id` bigint DEFAULT NULL COMMENT '关联场馆id（可选）',
  `category_id` bigint NOT NULL COMMENT '运动分类id',
  `title` varchar(128) NOT NULL COMMENT '标题',
  `images` varchar(1024) DEFAULT '' COMMENT '图片，逗号分隔',
  `content` varchar(2048) NOT NULL COMMENT '心得内容',
  `duration_minutes` int unsigned DEFAULT '0' COMMENT '运动时长（分钟）',
  `distance_km` decimal(6,2) DEFAULT '0.00' COMMENT '运动里程（公里）',
  `liked` int unsigned NOT NULL DEFAULT '0' COMMENT '点赞数',
  `comments` int unsigned NOT NULL DEFAULT '0' COMMENT '评论数',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_user_id` (`user_id`),
  KEY `idx_category_id` (`category_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='社区运动动态表';

-- 9. 动态评论表（预留扩展）
DROP TABLE IF EXISTS `post_comment`;
CREATE TABLE `post_comment` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `user_id` bigint NOT NULL COMMENT '评论用户id',
  `post_id` bigint NOT NULL COMMENT '动态id',
  `parent_id` bigint DEFAULT '0' COMMENT '父评论id，0为一级评论',
  `content` varchar(512) NOT NULL COMMENT '评论内容',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_post_id` (`post_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='动态评论表';

-- 10. 用户关注表（预留扩展）
DROP TABLE IF EXISTS `user_follow`;
CREATE TABLE `user_follow` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `user_id` bigint NOT NULL COMMENT '用户id',
  `follow_user_id` bigint NOT NULL COMMENT '被关注的用户id',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_user_follow` (`user_id`,`follow_user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='用户关注表';

SET FOREIGN_KEY_CHECKS = 1;

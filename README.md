# SportSpot

SportSpot 基于 Spring Boot、MySQL 与 Redis 构建，提供基于实时定位的附近场馆查询、场馆团购与限时秒杀、同城运动组局及 AI 运动助手等功能。

---

## 页面预览

<table>
  <tr>
    <td align="center" width="33%">
      <b>概览</b><br/><br/>
      <img src="doc/images/封面.png" width="220" alt="概览"/>
    </td>
    <td align="center" width="33%">
      <b>首页</b><br/><br/>
      <img src="doc/images/首页.png" width="220" alt="首页"/>
    </td>
    <td align="center" width="33%">
      <b>场馆详情</b><br/><br/>
      <img src="doc/images/场馆详情.png" width="220" alt="场馆详情"/>
    </td>
  </tr>
  <tr>
    <td align="center" width="33%">
      <b>特惠商城</b><br/><br/>
      <img src="doc/images/商城.png" width="220" alt="商城"/>
    </td>
    <td align="center" width="33%">
      <b>运动组局</b><br/><br/>
      <img src="doc/images/组局.png" width="220" alt="组局"/>
    </td>
    <td align="center" width="33%">
      <b>AI 助手</b><br/><br/>
      <img src="doc/images/Ai助手.png" width="220" alt="AI助手"/>
    </td>
  </tr>
</table>

---

## 技术栈

- **后端框架**：Spring Boot 2.7.18、Spring MVC、Spring AOP、MyBatis-Plus 3.5.3.1
- **数据与缓存**：MySQL 8.0、Redis 6.2、Redisson 3.20.0、Lua 脚本
- **外部服务**：高德地图 Web 服务 API、OpenAI 兼容大模型接口
- **工具与前端**：Hutool 5.8、Lombok、Knife4j 4.3（Swagger 文档）、原生 HTML/CSS/JS

---

## 核心功能

### 1. 附近场馆与多级缓存
- **真实位置拉取**：接入高德地图周边搜索与地理编码接口，支持城市切换与浏览器定位，实时同步附近运动场馆信息与门店实景图。
- **距离排序与本地检索**：通过 Redis GEO 按距离由近到远分页展示附近场馆；关键词搜索直接查询本地数据库，避免无关数据写入。
- **缓存防护**：启动时将存量场馆 ID 预热至 Redisson 布隆过滤器拦截非法查询，热点场馆详情采用逻辑过期配合线程池异步重建。

### 2. 场馆团购、秒杀与超时关单
- **套餐分类**：每个场馆支持「畅销套餐」（常规购买）与「特价秒杀」（限量抢购），订单号由 Redis 自增器生成。
- **异步秒杀**：通过 `seckill.lua` 原子校验库存与一人一单资格，校验通过后写入 Redis Stream 异步消费落库。
- **超时自动关单**：下单时向 Redisson 延迟队列投递任务，到期未支付则自动取消订单并回滚库存，同时提供模拟支付与已取消订单删除功能。

```mermaid
flowchart LR
    A["发起秒杀"] --> B["Lua 校验库存与一人一单"]
    B -->|通过| C["写入 Redis Stream 异步落库"]
    C --> D["投递 Redisson 延迟队列"]
    D --> E{"到期是否支付"}
    E -->|未支付| F["自动关单并回滚库存"]
    E -->|已支付| G["完成交易"]
```

### 3. 运动组局、限流与打卡
- **同城组局**：支持按运动分类和状态筛选、发起拼场、加入与退出组局，使用 Redisson 分布式锁防止并发加入超员。
- **接口限流**：基于 Spring AOP 与 Redis ZSet 滑动窗口实现 `@RateLimit` 注解，按 IP 或用户 ID 控制高频请求。
- **运动打卡**：使用 Redis BitMap 记录用户每月打卡记录，通过 `BITFIELD` 统计本月连续运动天数。

### 4. AI 运动助手
- 支持多轮连续对话，接收提问后会先检索当前位置附近的真实场馆、招募中的组局以及用户打卡数据，组装为上下文后请求大模型生成建议，并在回复下方附带可点击跳转的场馆卡片。

```mermaid
flowchart TD
    Q["用户提问 + 当前定位"] --> R["检索附近场馆与组局数据"]
    R --> P["组装上下文调用大模型"]
    P --> O["返回运动建议与场馆卡片"]
```

---

## Redis 数据结构应用

| 数据结构 / 组件 | Key 前缀 | 应用场景 |
| --- | --- | --- |
| String | `login:code:` / `cache:category:list` / `seckill:stock:` | 短信验证码、分类缓存、秒杀库存、本地互斥锁 |
| Hash | `login:token:` | 存储登录用户信息，配合双拦截器自动续期 |
| Set | `seckill:order:` | 记录秒杀券已下单用户，校验一人一单 |
| ZSet | `rate:limit:` | 滑动窗口分布式限流 |
| GEO | `venue:geo:` | 存储场馆经纬度，按距离搜索附近场馆 |
| BitMap | `sign:` | 记录用户月度打卡与连续打卡天数统计 |
| Stream | `stream.orders` | 秒杀订单异步削峰队列 |
| Redisson | `bloom:venue:id` / `order:delay:queue` | 场馆布隆过滤器、分布式锁、超时关单延迟队列 |

---

## 主要接口列表

| 模块 | 方法与路径 | 说明 |
| --- | --- | --- |
| 用户与打卡 | `POST /user/code`、`POST /user/login` | 发送验证码、验证码登录/注册 |
| | `GET /user/me`、`POST /user/sign`、`GET /user/sign/count` | 获取当前用户、每日打卡、连续打卡天数 |
| 分类与场馆 | `GET /category/list` | 查询全部运动分类 |
| | `GET /venue/nearby`、`GET /venue/search`、`GET /venue/{id}` | 附近场馆、本地关键词搜索、场馆详情 |
| | `GET /venue/city/search`、`GET /venue/city/regeo` | 城市名称解析与经纬度反查城市 |
| 优惠券与订单 | `GET /voucher/list/{venueId}`、`GET /voucher/mall`、`POST /voucher/seckill` | 场馆套餐、商城筛选列表、上架秒杀券 |
| | `POST /voucher-order/buy/{id}`、`POST /voucher-order/seckill/{id}` | 套餐购买、秒杀抢购 |
| | `POST /voucher-order/pay/{id}`、`GET /voucher-order/my`、`DELETE /voucher-order/{id}` | 模拟支付、我的订单、删除已取消订单 |
| 运动组局 | `POST /meetup`、`GET /meetup/list` | 发起组局、查询组局列表 |
| | `POST /meetup/join/{id}`、`DELETE /meetup/quit/{id}` | 加入组局、退出组局 |
| AI 助手 | `POST /ai/chat` | 多轮运动问答与附近场馆推荐 |

---

## 数据库表结构

初始化脚本位于 [sportspot.sql](sportspot.sql)，核心业务表如下：

| 表名 | 说明 |
| --- | --- |
| `sys_user` | 用户表（手机号、昵称、头像、运动宣言） |
| `sport_category` | 运动分类表（预置健身房、跑步、羽毛球等 8 个分类） |
| `sport_venue` | 运动场馆表（含高德 `amap_id`、门店图片、经纬度、均价与评分） |
| `venue_voucher` | 场馆套餐与优惠券表（区分普通畅销套餐与限量秒杀券） |
| `voucher_order` | 订单表（全局唯一 ID，状态含未支付、已支付、已核销、已取消） |
| `sport_meetup` | 运动组局表（人数上限、当前人数、开始时间、招募状态） |
| `meetup_member` | 组局成员表（`meetup_id` 与 `user_id` 联合唯一索引防重复加入） |

---

## 目录说明

```text
src/main/
├── java/com/grandbear/
│   ├── annotation/        # @RateLimit 限流注解
│   ├── aspect/            # 限流切面
│   ├── common/            # 统一返回与全局异常处理
│   ├── config/            # 拦截器、Redisson、Knife4j 配置
│   ├── controller/        # 各模块接口
│   ├── dto/               # 请求/响应对象
│   ├── entity/            # 数据库实体
│   ├── interceptor/       # 登录与 Token 刷新拦截器
│   ├── mapper/            # MyBatis-Plus Mapper
│   ├── service/           # 业务逻辑实现
│   └── utils/             # 缓存、ID 生成器、用户上下文等工具
└── resources/
    ├── lua/               # 限流与秒杀 Lua 脚本
    ├── static/            # index.html 前端页面
    └── application.yaml   # 默认配置（支持 application-local.yaml 本地覆盖）
```

---

## 本地运行

### 1. 环境准备
- JDK 17+
- Maven 3.8+
- MySQL 8.0+
- Redis 6.2+（需支持 `GEOSEARCH` 与 `Stream`）

### 2. 克隆代码并初始化数据库
```bash
git clone https://github.com/grandbear/SportSpot.git
cd SportSpot
```
在 MySQL 中执行根目录的 [sportspot.sql](sportspot.sql)，完成建库建表与运动分类初始化。

### 3. 配置本地环境变量
在 `src/main/resources/` 下新建 `application-local.yaml`（已在 `.gitignore` 中忽略，不会提交到仓库），填入本地数据库、Redis 及外部 API 密钥：

```yaml
spring:
  datasource:
    url: jdbc:mysql://127.0.0.1:3306/sportspot?useSSL=false&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true
    username: your-mysql-username
    password: your-mysql-password
  redis:
    host: 127.0.0.1
    port: 6379
    password: your-redis-password

amap:
  key: your-amap-key        # 高德开放平台 Web 服务 Key（用于拉取附近场馆与城市定位）

ai:
  base-url: https://dashscope.aliyuncs.com/compatible-mode/v1
  model: qwen-turbo
  api-key: your-ai-api-key  # OpenAI 兼容接口密钥（可选，未配置时自动走本地推荐）
```

### 4. 启动与访问
在 IDEA 中直接运行 `com.grandbear.SportspotApplication`，或在项目根目录执行：
```bash
mvn spring-boot:run
```
启动成功后即可访问：
- **Web 应用首页**：`http://localhost:8080/`
- **Knife4j 接口文档**：`http://localhost:8080/doc.html#/home`

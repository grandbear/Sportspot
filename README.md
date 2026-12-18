# Sportspot

Sportspot 基于 Spring Boot、MySQL 与 Redis 构建，提供基于实时定位的附近场馆查询、场馆团购与限时秒杀、同城运动组局及 AI 运动助手等功能。

---

## 页面预览

<table>
  <tr>
    <td align="center" width="33%">
      <b>平台概览</b><br/><br/>
      <img src="doc/images/封面.png" width="220" alt="平台概览"/>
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

- **后端**：Spring Boot 2.7.18、Spring AOP、MyBatis-Plus 3.5.3.1
- **数据库与缓存**：MySQL 8.0、Redis 6.2（GEO / Stream / BitMap / ZSet）、Redisson 3.20.0、Lua
- **外部接口**：高德地图 Web 服务 API、OpenAI 兼容大模型接口
- **其他**：Hutool、Knife4j（`/doc.html#/home`）、原生 HTML/CSS/JS

---

## 核心功能

### 1. 附近场馆与缓存查询
- 接入高德地图接口，根据用户定位或城市搜索拉取周边真实场馆信息与门店实景图，结合 Redis GEO 按距离排序展示，并支持本地关键词模糊搜索。
- 使用 Redisson 布隆过滤器拦截不存在的场馆查询，热点场馆详情采用逻辑过期缓存配合异步重建。

### 2. 场馆团购、秒杀与超时关单
- 场馆内提供「畅销套餐」（普通下单）与「特价秒杀」（限量抢购）两类套餐，订单号通过 Redis 自增生成。
- 秒杀请求通过 Lua 脚本校验库存与一人一单资格后写入 Redis Stream 异步落库，下单同时投递 Redisson 延迟队列，超时未支付自动取消订单并回滚库存。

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
- 支持发起、加入和退出同城运动组局，使用 Redisson 分布式锁防止并发加入超员。
- 基于 Spring AOP 与 Redis 实现 `@RateLimit` 接口限流，并使用 Redis BitMap 记录用户每日运动打卡与连续打卡天数。

### 4. AI 运动助手
- 支持多轮连续对话，提问时会先检索附近真实场馆、招募中的组局与打卡数据作为上下文，再调用大模型给出推荐与运动建议，同时提供可点击跳转的场馆卡片。

```mermaid
flowchart TD
    Q["用户提问 + 当前定位"] --> R["检索附近场馆与组局数据"]
    R --> P["组装上下文调用大模型"]
    P --> O["返回运动建议与场馆卡片"]
```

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

1. 准备环境：JDK 17+、Maven 3.8+、MySQL 8.0+、Redis 6.2+。
2. 导入数据库：在 MySQL 中执行根目录的 [sportspot.sql](sportspot.sql)。
3. 在 `src/main/resources/` 下新建 `application-local.yaml`（已在 `.gitignore` 中忽略），填入本地配置：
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
     key: your-amap-key

   ai:
     base-url: https://dashscope.aliyuncs.com/compatible-mode/v1
     model: qwen-turbo
     api-key: your-ai-api-key
   ```
4. 启动 `com.grandbear.SportspotApplication`，浏览器访问：
   - 前端页面：`http://localhost:8080/`
   - 接口文档：`http://localhost:8080/doc.html#/home`

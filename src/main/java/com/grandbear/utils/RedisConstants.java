package com.grandbear.utils;

public class RedisConstants {
    public static final String LOGIN_CODE_KEY = "login:code:";
    public static final Long LOGIN_CODE_TTL = 2L;
    public static final String LOGIN_USER_KEY = "login:token:";
    public static final Long LOGIN_USER_TTL = 30L;

    public static final String CATEGORY_LIST_KEY = "cache:category:list";
    public static final Long CATEGORY_LIST_TTL = 30L;

    public static final String CACHE_VENUE_KEY = "cache:venue:";
    public static final Long CACHE_VENUE_TTL = 30L;
    public static final Long CACHE_NULL_TTL = 2L;
    public static final String BLOOM_VENUE_KEY = "bloom:venue:id";

    public static final String VENUE_GEO_KEY = "venue:geo:";
    public static final String VENUE_SYNC_KEY = "venue:sync:";
    public static final Long VENUE_SYNC_TTL = 30L;
    public static final String USER_SIGN_KEY = "sign:";
    public static final String POST_LIKED_KEY = "post:liked:";
    public static final String SPORT_RANK_KEY = "rank:sport:";
    public static final String FOLLOW_KEY = "follows:";
    public static final String FEED_KEY = "feed:";

    public static final String SECKILL_STOCK_KEY = "seckill:stock:";
    public static final String SECKILL_ORDER_KEY = "seckill:order:";
    public static final String RATE_LIMIT_KEY = "rate:limit:";
}
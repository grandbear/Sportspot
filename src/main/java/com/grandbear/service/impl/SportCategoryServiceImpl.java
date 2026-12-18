package com.grandbear.service.impl;

import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.grandbear.common.Result;
import com.grandbear.entity.SportCategory;
import com.grandbear.mapper.SportCategoryMapper;
import com.grandbear.service.ISportCategoryService;
import com.grandbear.utils.RedisConstants;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.util.List;
import java.util.concurrent.TimeUnit;

@Service
public class SportCategoryServiceImpl extends ServiceImpl<SportCategoryMapper, SportCategory> implements ISportCategoryService {

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    @Override
    public Result queryCategoryList() {
        String key = RedisConstants.CATEGORY_LIST_KEY;
        String json = stringRedisTemplate.opsForValue().get(key);
        if (StrUtil.isNotBlank(json)) {
            List<SportCategory> list = JSONUtil.toList(json, SportCategory.class);
            return Result.ok(list);
        }
        List<SportCategory> list = query().orderByAsc("sort").list();
        if (list == null || list.isEmpty()) {
            return Result.fail("暂无运动分类数据");
        }
        stringRedisTemplate.opsForValue().set(key, JSONUtil.toJsonStr(list), RedisConstants.CATEGORY_LIST_TTL, TimeUnit.MINUTES);
        return Result.ok(list);
    }
}
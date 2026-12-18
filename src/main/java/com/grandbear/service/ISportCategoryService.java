package com.grandbear.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.grandbear.common.Result;
import com.grandbear.entity.SportCategory;

public interface ISportCategoryService extends IService<SportCategory> {
    Result queryCategoryList();
}
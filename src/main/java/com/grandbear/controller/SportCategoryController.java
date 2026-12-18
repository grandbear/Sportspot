package com.grandbear.controller;

import com.grandbear.common.Result;
import com.grandbear.service.ISportCategoryService;
import io.swagger.annotations.Api;
import io.swagger.annotations.ApiOperation;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.annotation.Resource;

@Api(tags = "运动分类模块")
@RestController
@RequestMapping("/category")
public class SportCategoryController {

    @Resource
    private ISportCategoryService categoryService;

    @ApiOperation("查询所有运动分类")
    @GetMapping("/list")
    public Result queryCategoryList() {
        return categoryService.queryCategoryList();
    }
}
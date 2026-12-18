package com.grandbear.controller;

import cn.hutool.core.bean.BeanUtil;
import com.grandbear.annotation.RateLimit;
import com.grandbear.common.Result;
import com.grandbear.dto.LoginFormDTO;
import com.grandbear.dto.UserDTO;
import com.grandbear.entity.SysUser;
import com.grandbear.service.IUserService;
import com.grandbear.utils.UserHolder;
import io.swagger.annotations.Api;
import io.swagger.annotations.ApiOperation;
import org.springframework.web.bind.annotation.*;

import javax.annotation.Resource;

@Api(tags = "用户与运动打卡模块")
@RestController
@RequestMapping("/user")
public class UserController {

    @Resource
    private IUserService userService;

    @ApiOperation("发送短信验证码（60秒内最多3次）")
    @RateLimit(key = "user:code", time = 60, count = 3, limitType = RateLimit.LimitType.IP)
    @PostMapping("/code")
    public Result sendCode(@RequestParam("phone") String phone) {
        return userService.sendCode(phone);
    }

    @ApiOperation("验证码登录/注册")
    @PostMapping("/login")
    public Result login(@RequestBody LoginFormDTO loginForm) {
        return userService.login(loginForm);
    }

    @ApiOperation("获取当前登录用户信息")
    @GetMapping("/me")
    public Result me() {
        return Result.ok(UserHolder.getUser());
    }

    @ApiOperation("根据ID查询用户详情")
    @GetMapping("/{id}")
    public Result queryUserById(@PathVariable("id") Long userId) {
        SysUser user = userService.getById(userId);
        if (user == null) {
            return Result.ok();
        }
        return Result.ok(BeanUtil.copyProperties(user, UserDTO.class));
    }

    @ApiOperation("每日运动打卡")
    @PostMapping("/sign")
    public Result sign() {
        return userService.sign();
    }

    @ApiOperation("统计本月连续运动天数")
    @GetMapping("/sign/count")
    public Result signCount() {
        return userService.signCount();
    }
}
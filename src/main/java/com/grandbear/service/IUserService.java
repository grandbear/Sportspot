package com.grandbear.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.grandbear.common.Result;
import com.grandbear.dto.LoginFormDTO;
import com.grandbear.entity.SysUser;

public interface IUserService extends IService<SysUser> {
    Result sendCode(String phone);
    Result login(LoginFormDTO loginForm);
    Result sign();
    Result signCount();
}
package com.grandbear.utils;

import cn.hutool.core.util.StrUtil;

public class RegexUtils {
    private static final String PHONE_REGEX = "^1([38][0-9]|4[579]|5[0-3,5-9]|6[6]|7[0135678]|9[89])\\d{8}$";

    public static boolean isPhoneInvalid(String phone) {
        return StrUtil.isBlank(phone) || !phone.matches(PHONE_REGEX);
    }
}
package com.grandbear.controller;

import com.grandbear.annotation.RateLimit;
import com.grandbear.common.Result;
import com.grandbear.dto.AiChatRequest;
import com.grandbear.service.IAiService;
import io.swagger.annotations.Api;
import io.swagger.annotations.ApiOperation;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.annotation.Resource;

@Api(tags = "AI 运动助手模块")
@RestController
@RequestMapping("/ai")
public class AiController {

    @Resource
    private IAiService aiService;

    @ApiOperation("AI 运动决策助手（轻量RAG + 多轮对话 + 限流保护）")
    @RateLimit(key = "ai:chat", time = 60, count = 8, limitType = RateLimit.LimitType.IP)
    @PostMapping("/chat")
    public Result chat(@RequestBody AiChatRequest request) {
        return aiService.chat(request);
    }
}

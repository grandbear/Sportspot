package com.grandbear.service.impl;

import cn.hutool.core.util.StrUtil;
import cn.hutool.http.HttpRequest;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.grandbear.common.Result;
import com.grandbear.dto.AiChatRequest;
import com.grandbear.dto.AiChatResponse;
import com.grandbear.entity.SportCategory;
import com.grandbear.entity.SportMeetup;
import com.grandbear.entity.SportVenue;
import com.grandbear.service.IAiService;
import com.grandbear.service.ISportCategoryService;
import com.grandbear.service.ISportMeetupService;
import com.grandbear.service.ISportVenueService;
import com.grandbear.service.IUserService;
import com.grandbear.utils.UserHolder;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
public class AiServiceImpl implements IAiService {

    @Value("${ai.base-url:https://dashscope.aliyuncs.com/compatible-mode/v1}")
    private String baseUrl;

    @Value("${ai.model:qwen-turbo}")
    private String model;

    @Value("${ai.api-key:}")
    private String apiKey;

    @Resource
    private ISportCategoryService categoryService;

    @Resource
    private ISportVenueService venueService;

    @Resource
    private ISportMeetupService meetupService;

    @Resource
    private IUserService userService;

    @Override
    @SuppressWarnings("unchecked")
    public Result chat(AiChatRequest request) {
        if (request == null || StrUtil.isBlank(request.getMessage())) {
            return Result.fail("请输入你想咨询的问题");
        }
        String userMsg = request.getMessage().trim();
        Double x = request.getX() != null ? request.getX() : 116.46;
        Double y = request.getY() != null ? request.getY() : 39.92;
        String cityName = StrUtil.isNotBlank(request.getCityName()) ? request.getCityName() : "当前位置";

        // 1. 检索上下文：优先匹配问题中提到的运动分类，再补充附近全部场馆
        List<SportCategory> allCategories = categoryService.list();
        Map<Long, String> catNameMap = allCategories.stream()
                .collect(Collectors.toMap(SportCategory::getId, SportCategory::getName, (a, b) -> a));

        Map<Long, SportVenue> venueCandidates = new LinkedHashMap<>();
        for (SportCategory cat : allCategories) {
            String kw = cat.getName().replaceAll("[馆房场]$", "");
            if (userMsg.contains(cat.getName()) || userMsg.contains(kw)) {
                Result catRes = venueService.queryNearbyVenues(cat.getId(), 1, x, y, false);
                if (catRes.getSuccess() && catRes.getData() instanceof List) {
                    List<SportVenue> list = (List<SportVenue>) catRes.getData();
                    for (SportVenue v : list) {
                        venueCandidates.putIfAbsent(v.getId(), v);
                    }
                }
            }
        }
        Result allRes = venueService.queryNearbyVenues(0L, 1, x, y, false);
        if (allRes.getSuccess() && allRes.getData() instanceof List) {
            List<SportVenue> list = (List<SportVenue>) allRes.getData();
            for (SportVenue v : list) {
                if (venueCandidates.size() >= 12) {
                    break;
                }
                venueCandidates.putIfAbsent(v.getId(), v);
            }
        }
        List<SportVenue> nearbyVenues = new ArrayList<>(venueCandidates.values());

        // 2. 检索招募中的真实组局
        List<SportMeetup> openMeetups = meetupService.query()
                .eq("status", 1)
                .orderByAsc("start_time")
                .last("LIMIT 6")
                .list();

        // 3. 若用户已登录，读取本月连续打卡天数
        String userSignInfo = "未登录";
        if (UserHolder.getUser() != null) {
            Result signRes = userService.signCount();
            userSignInfo = "本月已连续打卡 " + (signRes.getSuccess() ? signRes.getData() : 0) + " 天";
        }

        // 4. 构造 System Prompt（含三类无上下文边界约束）
        String systemPrompt = buildSystemPrompt(cityName, nearbyVenues, catNameMap, openMeetups, userSignInfo);

        // 5. 若未配置有效 API Key，仅在后端打日志并静默降级为本地推荐
        if (StrUtil.isBlank(apiKey) || apiKey.contains("你的")) {
            log.warn("未配置有效 AI API Key，本次请求已静默降级为本地推荐");
            return Result.ok(buildFallbackResponse(cityName, nearbyVenues, openMeetups));
        }

        // 6. 组装多轮对话消息并调用 OpenAI 兼容接口
        try {
            JSONArray messages = new JSONArray();
            messages.add(new JSONObject().set("role", "system").set("content", systemPrompt));

            if (request.getHistory() != null && !request.getHistory().isEmpty()) {
                int start = Math.max(0, request.getHistory().size() - 6);
                for (int i = start; i < request.getHistory().size(); i++) {
                    AiChatRequest.ChatMessage h = request.getHistory().get(i);
                    if (StrUtil.isNotBlank(h.getRole()) && StrUtil.isNotBlank(h.getContent())) {
                        messages.add(new JSONObject()
                                .set("role", "assistant".equals(h.getRole()) ? "assistant" : "user")
                                .set("content", h.getContent()));
                    }
                }
            }
            messages.add(new JSONObject().set("role", "user").set("content", userMsg));

            JSONObject payload = new JSONObject()
                    .set("model", model)
                    .set("messages", messages)
                    .set("temperature", 0.6);

            String url = baseUrl.replaceAll("/+$", "") + "/chat/completions";
            String respBody = HttpRequest.post(url)
                    .header("Authorization", "Bearer " + apiKey.trim())
                    .header("Content-Type", "application/json")
                    .body(payload.toString())
                    .timeout(15000)
                    .execute()
                    .body();

            JSONObject json = JSONUtil.parseObj(respBody);
            JSONArray choices = json.getJSONArray("choices");
            if (choices == null || choices.isEmpty()) {
                log.error("AI 接口返回异常：{}", respBody);
                return Result.ok(buildFallbackResponse(cityName, nearbyVenues, openMeetups));
            }

            String reply = choices.getJSONObject(0).getByPath("message.content", String.class);
            List<SportVenue> mentioned = matchMentionedVenues(reply, nearbyVenues);
            return Result.ok(new AiChatResponse(reply, mentioned));
        } catch (Exception e) {
            log.error("调用 AI 接口失败，已静默降级为本地推荐", e);
            return Result.ok(buildFallbackResponse(cityName, nearbyVenues, openMeetups));
        }
    }

    private String buildSystemPrompt(String cityName, List<SportVenue> venues, Map<Long, String> catNameMap,
                                     List<SportMeetup> meetups, String userSignInfo) {
        StringBuilder sb = new StringBuilder();
        sb.append("你是 SportSpot 同城运动平台的专业 AI 运动助手，回答要简洁、亲切、有条理。\n");
        sb.append("请严格遵守以下 3 条回答边界：\n");
        sb.append("1. 【场馆与组局推荐】涉及具体场馆名称、距离、价格、评分或组局信息时，必须且只能基于下方提供的实时数据回答，严禁编造不存在的场馆或价格；如果用户询问的特定运动或场馆在下方数据中没有，请如实告知当前位置附近暂未收录该类场馆，并礼貌推荐列表中的其他替代选择或建议切换城市。\n");
        sb.append("2. 【通用运动建议】如果用户咨询训练计划、热身拉伸、减脂方法、运动注意事项等通用知识，请直接运用专业运动知识热情解答。\n");
        sb.append("3. 【无关话题】遇到与运动健身、场馆、组局完全无关的问题，请礼貌婉拒并将话题引导回运动。\n");
        sb.append("4. 【输出格式】请使用自然清晰的纯文本分点排版（可用 • 或 1. 2. 3.），严禁使用 Markdown 表格（|---|）或 ** 等 Markdown 语法符号。\n\n");
        sb.append("当前用户城市：").append(cityName).append("，打卡状态：").append(userSignInfo).append("\n");
        sb.append("附近真实场馆列表（按当前位置检索）：\n");
        if (venues.isEmpty()) {
            sb.append("- 暂无附近场馆数据\n");
        } else {
            for (SportVenue v : venues) {
                String dist = v.getDistance() != null
                        ? (v.getDistance() >= 1000 ? String.format("%.1fkm", v.getDistance() / 1000) : Math.round(v.getDistance()) + "m")
                        : "未知距离";
                String score = v.getScore() != null ? String.format("%.1f", v.getScore() / 10.0) : "4.8";
                sb.append(String.format("- %s（分类:%s, 距离:%s, 均价:%d元, 评分:%s, 地址:%s %s）\n",
                        v.getName(), catNameMap.getOrDefault(v.getCategoryId(), "运动"),
                        dist, v.getAvgPrice() != null ? v.getAvgPrice() : 68,
                        score, StrUtil.nullToEmpty(v.getArea()), StrUtil.nullToEmpty(v.getAddress())));
            }
        }
        sb.append("\n当前招募中的组局：\n");
        if (meetups.isEmpty()) {
            sb.append("- 暂无招募中的组局\n");
        } else {
            for (SportMeetup m : meetups) {
                sb.append(String.format("- %s（人数:%d/%d, 开始时间:%s, 场馆ID:%d）\n",
                        m.getTitle(), m.getCurrentPeople(), m.getMaxPeople(), m.getStartTime(), m.getVenueId()));
            }
        }
        return sb.toString();
    }

    private List<SportVenue> matchMentionedVenues(String reply, List<SportVenue> candidates) {
        if (StrUtil.isBlank(reply) || candidates.isEmpty()) {
            return Collections.emptyList();
        }
        List<SportVenue> matched = new ArrayList<>();
        for (SportVenue v : candidates) {
            if (reply.contains(v.getName())) {
                matched.add(v);
                if (matched.size() >= 3) {
                    break;
                }
            }
        }
        return matched;
    }

    private AiChatResponse buildFallbackResponse(String cityName, List<SportVenue> venues,
                                                 List<SportMeetup> meetups) {
        StringBuilder sb = new StringBuilder();
        List<SportVenue> topVenues = venues.stream().limit(3).collect(Collectors.toList());
        if (topVenues.isEmpty()) {
            sb.append("当前 ").append(cityName).append(" 附近暂无场馆数据，可以先点击左上角切换城市试试。");
        } else {
            sb.append("为你优先挑选了 ").append(cityName).append(" 附近距离最近的几家高分场馆：\n");
            for (SportVenue v : topVenues) {
                String dist = v.getDistance() != null ? Math.round(v.getDistance()) + "m" : "";
                sb.append("• ").append(v.getName()).append("（").append(dist).append("，人均 ¥")
                        .append(v.getAvgPrice() != null ? v.getAvgPrice() : 68).append("）\n");
            }
        }
        if (!meetups.isEmpty()) {
            SportMeetup m = meetups.get(0);
            sb.append("\n目前还有招募中的组局「").append(m.getTitle()).append("」（")
                    .append(m.getCurrentPeople()).append("/").append(m.getMaxPeople()).append("人），可以去「组局」页看看！");
        }
        return new AiChatResponse(sb.toString(), topVenues);
    }
}

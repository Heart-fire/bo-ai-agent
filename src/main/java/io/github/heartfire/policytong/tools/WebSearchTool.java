package io.github.heartfire.policytong.tools;

import cn.hutool.http.HttpRequest;
import cn.hutool.json.JSONUtil;
import io.github.heartfire.policytong.constant.BigModelConstant;
import io.github.heartfire.policytong.tools.dto.BigModelWebSearchRequest;
import io.github.heartfire.policytong.tools.dto.BigModelWebSearchResponse;
import io.github.heartfire.policytong.tools.dto.SearchResult;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 网页搜索工具类
 */
@Slf4j
@Component
public class WebSearchTool {

    @Value("${bigmodel.api-key}")
    private String apiKey;

    /**
     * 网页搜索
     * @param searchQuery 搜索关键词
     * @return 搜索结果 JSON 字符串
     */
    @Tool(description = "搜索官方政策资料，返回来源与摘要")
    public String webSearch(@ToolParam(description = "搜索关键词") String searchQuery) {
        return webSearchAdvanced(searchQuery, 5, "gov.cn", null);
    }


    /**
     * 网页搜索（集成搜狗搜索）
     * @param searchQuery 搜索关键词
     * @param count 返回结果数量
     * @param domainFilter 域名过滤
     * @param recencyFilter 时间过滤（noLimit/day/week/month/year）
     * @return 搜索结果 JSON 字符串
     */
    @Tool(description = "按关键词、官方域名和时间范围搜索资料")
    public String webSearchAdvanced(
            @ToolParam(description = "搜索关键词") String searchQuery,
            @ToolParam(description = "返回条数，默认五条，最多十条") Integer count,
            @ToolParam(description = "官方域名，例如 beijing.gov.cn") String domainFilter,
            @ToolParam(description = "时间范围：noLimit 不限、day 一天、week 一周、month 一月、year 一年") String recencyFilter
    ) {
        if (searchQuery == null || searchQuery.isBlank() || searchQuery.length() > 2000) {
            throw new IllegalArgumentException("搜索关键词长度需为 1 至 2000 字符");
        }
        int requestedCount = Math.max(1, Math.min(count == null ? 5 : count, 10));
        String officialDomain = domainFilter == null || domainFilter.isBlank() ? "gov.cn" : domainFilter.toLowerCase(java.util.Locale.ROOT);
        if (!(officialDomain.equals("gov.cn") || officialDomain.endsWith(".gov.cn")) || officialDomain.contains("/") || officialDomain.contains("@")) {
            throw new IllegalArgumentException("政策搜索只允许 gov.cn 官方域名");
        }
        try {
            BigModelWebSearchRequest request = BigModelWebSearchRequest.builder()
                    .search_query(searchQuery)
                    .search_engine("search_pro_sogou") // 搜狗搜索
                    .search_intent(false)
                    .count(requestedCount)
                    .search_domain_filter(officialDomain)
                    .search_recency_filter(recencyFilter != null ? recencyFilter : "noLimit")
                    .content_size("medium")
                    .build();

            String responseBody;
            try (var httpResponse = HttpRequest.post(BigModelConstant.WEB_SEARCH_URL)
                    .header("Authorization", "Bearer " + apiKey)
                    .body(JSONUtil.toJsonStr(request))
                    .timeout(20000)
                    .execute()) {
                if (httpResponse.getStatus() != 200) throw new IllegalStateException("搜索服务请求失败，状态码：" + httpResponse.getStatus());
                responseBody = httpResponse.body();
            }

            BigModelWebSearchResponse response = JSONUtil.toBean(responseBody, BigModelWebSearchResponse.class);

            // 格式化输出搜索结果，强制只返回发布时间最新的 1 条
            return JSONUtil.toJsonStr(formatSearchResult(response, requestedCount));

        } catch (Exception e) {
            log.error("网页搜索失败", e);
            return "网页搜索失败: " + e.getMessage();
        }
    }


    /**
     * 格式化搜索结果（简洁格式，用于 LLM 总结）
     */
    public List<SearchResult> formatSearchResult(BigModelWebSearchResponse response, int requestedCount) {
        if (response == null || response.getSearch_result() == null) {
            return Collections.emptyList();
        }

        List<SearchResult> results = new ArrayList<>(response.getSearch_result());

        // 排序
        results.sort((o1, o2) -> {
            String d1 = o1.getPublish_date();
            String d2 = o2.getPublish_date();
            if (d1 == null && d2 == null) return 0;
            if (d1 == null) return 1;
            if (d2 == null) return -1;
            return d2.compareTo(d1);
        });

        int limit = Math.min(Math.max(1, Math.min(requestedCount, 10)), results.size());

        List<SearchResult> list = new ArrayList<>();

        for (int i = 0; i < limit; i++) {
            SearchResult r = results.get(i);

            SearchResult dto = new SearchResult();
            dto.setTitle(cleanText(r.getTitle()));
            dto.setLink(cleanText(r.getLink()));
            dto.setContent(cleanText(r.getContent()));
            dto.setPublish_date(r.getPublish_date());

            list.add(dto);
        }

        return list;
    }

    /**
     * 清理文本，去除换行、多余空白、常见gov网站噪音
     */
    private String cleanText(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }

        // 1. 去换行
        text = text.replaceAll("[\\r\\n]+", " ");

        // 2. 去多余空白
        text = text.replaceAll("\\s+", " ").trim();

        // 3. 过滤政务网站常见噪音
        text = text.replaceAll("我在听.*?再说一遍吧", "");
        text = text.replaceAll("切换区域", "");
        text = text.replaceAll("切换简洁版", "");

        return text.trim();
    }
}

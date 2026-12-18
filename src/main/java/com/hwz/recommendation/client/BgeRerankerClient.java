package com.hwz.recommendation.client;

import lombok.Data;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 调用 BGE 的 /rank 接口，按语义相关度返回卡片主键和分数。 */
@Component
public class BgeRerankerClient {
    private final RestTemplate restTemplate;
    private final String baseUrl;

    public BgeRerankerClient(RestTemplateBuilder builder,
                             @Value("${labcore.bge.base-url:http://127.0.0.1:8001}") String baseUrl) {
        this.baseUrl = baseUrl;
        this.restTemplate = builder.setConnectTimeout(Duration.ofSeconds(2))
                .setReadTimeout(Duration.ofSeconds(15))
                .build();
    }

    public List<CardScore> rank(String query, int k) {
        // 当前服务使用固定的 12 张学习卡片，参数范围与 FastAPI 保持一致。
        if (!StringUtils.hasText(query) || query.codePointCount(0, query.length()) > 240) {
            throw new IllegalArgumentException("知识点文本不能为空且不能超过 240 个字符");
        }
        if (k < 1 || k > 12) {
            throw new IllegalArgumentException("返回卡片数量应为 1 到 12");
        }

        URI uri = UriComponentsBuilder.fromHttpUrl(baseUrl).pathSegment("rank")
                .queryParam("q", "{query}").queryParam("k", "{k}")
                .encode().buildAndExpand(query, k).toUri();
        RankResponse response = restTemplate.getForObject(uri, RankResponse.class);
        if (response == null || response.results == null || response.results.size() != k) {
            throw new RestClientException("BGE 返回的卡片数量异常");
        }
        Set<Long> seen = new HashSet<>();
        for (CardScore card : response.results) {
            if (card == null || card.itemPk == null || card.itemPk <= 0 || !seen.add(card.itemPk)
                    || card.score == null || !Double.isFinite(card.score) || card.score < 0 || card.score > 1) {
                throw new RestClientException("BGE 返回的卡片主键或分数异常");
            }
        }
        return response.results;
    }

    @Data
    private static class RankResponse {
        private List<CardScore> results;
    }

    @Data
    public static class CardScore {
        private Long itemPk;
        private Double score;
    }
}

package com.hwz.recommendation.client;

import com.hwz.recommendation.client.BgeRerankerClient.CardScore;
import com.hwz.recommendation.dto.CardDocument;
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
import java.util.*;

/** 为当前已发布卡片逐批评分。每批都返回全部结果，合并后再排序。 */
@Component
public class DynamicBgeClient {
    private static final int BATCH_SIZE = 16;
    private final RestTemplate http;
    private final URI endpoint;

    public DynamicBgeClient(RestTemplateBuilder builder,
                            @Value("${labcore.bge.dynamic-url:http://127.0.0.1:8002}") String baseUrl) {
        this.endpoint = UriComponentsBuilder.fromHttpUrl(baseUrl).pathSegment("rerank").build().toUri();
        this.http = builder.setConnectTimeout(Duration.ofSeconds(2))
                .setReadTimeout(Duration.ofSeconds(20)).build();
    }

    public List<CardScore> rank(String query, List<CardDocument> documents) {
        if (!StringUtils.hasText(query) || query.codePointCount(0, query.length()) > 240) {
            throw new IllegalArgumentException("知识点文本不能为空且不能超过 240 个字符");
        }
        Set<Long> ids = new HashSet<>();
        for (CardDocument doc : documents) {
            if (doc == null || doc.getItemPk() == null || doc.getItemPk() <= 0
                    || !ids.add(doc.getItemPk()) || !StringUtils.hasText(doc.getText())) {
                throw new IllegalArgumentException("卡片主键重复、无效或文本为空");
            }
        }
        List<CardScore> scores = new ArrayList<>(documents.size());
        for (int start = 0; start < documents.size(); start += BATCH_SIZE) {
            List<CardDocument> batch = documents.subList(start, Math.min(start + BATCH_SIZE, documents.size()));
            scores.addAll(scoreBatch(query, batch));
        }
        scores.sort(Comparator.comparing(CardScore::getScore).reversed().thenComparing(CardScore::getItemPk));
        return scores;
    }

    private List<CardScore> scoreBatch(String query, List<CardDocument> batch) {
        Map<String, Object> body = new HashMap<>();
        body.put("query", query);
        body.put("documents", batch);
        RankResponse response = http.postForObject(endpoint, body, RankResponse.class);
        if (response == null || response.results == null || response.results.size() != batch.size()) {
            throw new RestClientException("BGE 未返回完整批次");
        }
        Set<Long> pending = new HashSet<>();
        batch.forEach(doc -> pending.add(doc.getItemPk()));
        for (CardScore card : response.results) {
            if (card == null || !pending.remove(card.getItemPk()) || card.getScore() == null
                    || !Double.isFinite(card.getScore()) || card.getScore() < 0 || card.getScore() > 1) {
                throw new RestClientException("BGE 返回的卡片主键或分数异常");
            }
        }
        return response.results;
    }

    @Data
    private static class RankResponse {
        private List<CardScore> results;
    }
}

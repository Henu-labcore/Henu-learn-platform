package com.hwz.recommendation.service;

import com.hwz.recommendation.dto.CardDocument;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

import java.util.List;
import java.util.Map;

/** 应用启动后在后台预热全部启用知识点的语义分缓存。 */
@Component
public class RecommendationWarmup {
    private static final Logger log = LoggerFactory.getLogger(RecommendationWarmup.class);
    private final PublishedCardService cards;
    private final SemanticScoreCache semanticCache;
    private final JdbcTemplate jdbc;
    private final boolean enabled;

    public RecommendationWarmup(PublishedCardService cards, SemanticScoreCache semanticCache,
                                JdbcTemplate jdbc,
                                @Value("${labcore.recommendation.warmup-enabled:true}") boolean enabled) {
        this.cards = cards;
        this.semanticCache = semanticCache;
        this.jdbc = jdbc;
        this.enabled = enabled;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onReady() {
        if (!enabled) {
            return;
        }
        Thread thread = new Thread(this::warmUp, "recommendation-warmup");
        thread.setDaemon(true);
        thread.start();
    }

    void warmUp() {
        try {
            List<CardDocument> documents = cards.loadPublished();
            if (documents.isEmpty()) {
                return;
            }
            List<Map<String, Object>> points = jdbc.queryForList(
                    "SELECT name, description FROM knowledge_point WHERE status = 'ACTIVE' ORDER BY sort_order, knowledge_point_id");
            long started = System.currentTimeMillis();
            int warmed = 0;
            for (Map<String, Object> point : points) {
                Object name = point.get("name");
                Object description = point.get("description");
                String query = PersonalizedRecommendationService.queryFor(
                        name == null ? null : name.toString(),
                        description == null ? null : description.toString());
                if (query == null) {
                    continue;
                }
                semanticCache.rank(query, documents);
                warmed++;
            }
            log.info("推荐语义分预热完成：{} 个知识点，耗时 {} ms", warmed, System.currentTimeMillis() - started);
        } catch (RestClientException unavailable) {
            log.warn("推荐模型服务不可用，跳过语义分预热：{}", unavailable.getMessage());
        } catch (RuntimeException failure) {
            log.warn("推荐语义分预热失败：{}", failure.getMessage());
        }
    }
}

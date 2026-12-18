package com.hwz.recommendation.service;

import com.hwz.recommendation.client.BgeRerankerClient.CardScore;
import com.hwz.recommendation.client.DynamicBgeClient;
import com.hwz.recommendation.dto.CardDocument;
import com.hwz.recommendation.service.WeakPointService.WeakPoint;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** 以已发布卡片为候选，根据当前学生的薄弱知识点生成推荐。 */
@Service
public class PersonalizedRecommendationService {
    private final WeakPointService weakPoints;
    private final PublishedCardService cards;
    private final SemanticScoreCache bge;
    private final double minRelevance;

    @Autowired
    public PersonalizedRecommendationService(WeakPointService weakPoints, PublishedCardService cards,
                                             SemanticScoreCache bge,
                                             @Value("${labcore.recommendation.min-relevance:0.5}") double minRelevance) {
        if (!Double.isFinite(minRelevance) || minRelevance < 0 || minRelevance > 1) {
            throw new IllegalArgumentException("最低语义相关度应在 0 到 1 之间");
        }
        this.weakPoints = weakPoints;
        this.cards = cards;
        this.bge = bge;
        this.minRelevance = minRelevance;
    }

    PersonalizedRecommendationService(WeakPointService weakPoints, PublishedCardService cards,
                                      DynamicBgeClient bge, double minRelevance) {
        this(weakPoints, cards,
                new SemanticScoreCache(bge, 0, 1, "bge-reranker-v2-m3", System::currentTimeMillis),
                minRelevance);
    }

    public List<Recommendation> recommendForCurrentStudent() {
        List<WeakPoint> points = weakPoints.getMyWeakPoints();
        if (points.isEmpty()) {
            return Collections.emptyList();
        }
        List<CardDocument> documents = cards.loadPublished();
        if (documents.isEmpty()) {
            return Collections.emptyList();
        }

        Map<Long, Recommendation> best = new HashMap<>();
        for (WeakPoint point : points) {
            // 只向模型发送知识点和卡片文本，学生掌握度留在后端计算。
            double gap = BigDecimal.ONE.subtract(point.getMasteryScore().movePointLeft(2)).doubleValue();
            if (gap <= 0) {
                continue;
            }
            String query = queryFor(point.getKnowledgePointName(), point.getDescription());
            if (query == null) {
                continue;
            }
            for (CardScore match : bge.rank(query, documents)) {
                double relevance = match.getScore();
                if (relevance < minRelevance) {
                    continue;
                }
                double priority = relevance * gap;
                Recommendation previous = best.get(match.getItemPk());
                // 同一卡片只保留优先级最高的匹配。相同分数沿用原薄弱点顺序。
                if (previous == null || priority > previous.getPriorityScore()) {
                    best.put(match.getItemPk(), new Recommendation(match.getItemPk(),
                            point.getKnowledgePointId(), point.getKnowledgePointName(),
                            point.getMasteryScore(), point.getRiskLevel(), relevance, priority));
                }
            }
        }
        return best.values().stream()
                .sorted(Comparator.comparingDouble(Recommendation::getPriorityScore).reversed()
                        .thenComparing(Recommendation::getItemPk))
                .limit(3)
                .collect(Collectors.toList());
    }

    static String queryFor(String name, String description) {
        if (!StringUtils.hasText(name)) {
            return null;
        }
        String text = name.trim();
        if (StringUtils.hasText(description)) {
            text += "。" + description.trim();
        }
        return text.codePointCount(0, text.length()) <= 240
                ? text : text.substring(0, text.offsetByCodePoints(0, 240));
    }

    @lombok.Value
    public static class Recommendation {
        Long itemPk;
        Long knowledgePointId;
        String knowledgePointName;
        BigDecimal masteryScore;
        String riskLevel;
        double semanticScore;
        double priorityScore;

        public String getReason() {
            return "你对“" + knowledgePointName + "”的掌握度为 "
                    + masteryScore.stripTrailingZeros().toPlainString() + "%，建议用这张相关卡片复习。";
        }
    }
}

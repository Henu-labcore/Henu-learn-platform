package com.hwz.recommendation.controller;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.hwz.common.Result;
import com.hwz.recommendation.service.PersonalizedRecommendationService;
import com.hwz.recommendation.service.PersonalizedRecommendationService.Recommendation;
import com.hwz.user.entity.LearningItem;
import com.hwz.user.mapper.LearningItemMapper;
import lombok.RequiredArgsConstructor;
import lombok.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClientException;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/recommendation")
@RequiredArgsConstructor
public class RecommendationController {
    private final PersonalizedRecommendationService recommendations;
    private final LearningItemMapper items;

    @GetMapping("/me")
    public Result<List<RecommendedCard>> myRecommendations() {
        List<Recommendation> ranked = recommendations.recommendForCurrentStudent();
        if (ranked.isEmpty()) {
            return Result.ok(Collections.emptyList());
        }

        // 推理期间卡片可能已下架。批量查询最新展示字段，按原推荐顺序返回。
        List<Long> ids = ranked.stream().map(Recommendation::getItemPk).collect(Collectors.toList());
        Map<Long, LearningItem> published = items.selectList(new QueryWrapper<LearningItem>()
                        .select("item_pk", "title", "summary", "difficulty", "duration")
                        .eq("status", "PUBLISHED").in("item_pk", ids))
                .stream().collect(Collectors.toMap(LearningItem::getItemPk, Function.identity()));
        return Result.ok(ranked.stream()
                .filter(r -> published.containsKey(r.getItemPk()))
                .map(r -> new RecommendedCard(r, published.get(r.getItemPk())))
                .collect(Collectors.toList()));
    }

    @ExceptionHandler(RestClientException.class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    public Result<Void> modelUnavailable() {
        return Result.fail("推荐服务暂时不可用，请稍后重试");
    }

    @Value
    public static class RecommendedCard {
        @JsonUnwrapped
        Recommendation recommendation;
        String title;
        String summary;
        String difficulty;
        String duration;
        String learningPath;

        RecommendedCard(Recommendation recommendation, LearningItem item) {
            this.recommendation = recommendation;
            this.title = item.getTitle();
            this.summary = item.getSummary();
            this.difficulty = item.getDifficulty();
            this.duration = item.getDuration();
            this.learningPath = "/learning/item/" + item.getItemPk();
        }
    }
}

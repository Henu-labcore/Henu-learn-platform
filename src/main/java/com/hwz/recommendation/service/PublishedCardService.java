package com.hwz.recommendation.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hwz.recommendation.dto.CardDocument;
import com.hwz.user.entity.LearningItem;
import com.hwz.user.mapper.LearningItemMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.StringJoiner;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
public class PublishedCardService {
    private final LearningItemMapper items;
    private final ObjectMapper mapper;

    /** 每次重新查询，发布、编辑和下架在下一次读取时生效。 */
    public List<CardDocument> loadPublished() {
        return items.selectList(new QueryWrapper<LearningItem>()
                        .select("item_pk", "title", "summary", "objectives")
                        .eq("status", "PUBLISHED").orderByAsc("item_pk"))
                .stream()
                .map(this::document)
                .filter(doc -> !doc.getText().isEmpty())
                .collect(Collectors.toList());
    }

    private CardDocument document(LearningItem item) {
        String text = Stream.of(item.getTitle(), item.getSummary(), objectives(item.getObjectives()))
                .filter(StringUtils::hasText)
                .map(String::trim)
                .collect(Collectors.joining("。"));
        if (text.codePointCount(0, text.length()) > 4096) {
            text = text.substring(0, text.offsetByCodePoints(0, 4096));
        }
        return new CardDocument(item.getItemPk(), text);
    }

    private String objectives(String raw) {
        if (!StringUtils.hasText(raw)) {
            return "";
        }
        String value = raw.trim();
        if (!value.startsWith("[") && !value.startsWith("\"")) {
            return value;
        }
        try {
            JsonNode node = mapper.readTree(value);
            if (node.isTextual()) {
                return node.textValue();
            }
            StringJoiner goals = new StringJoiner("；");
            for (JsonNode goal : node) {
                if (goal.isTextual() && StringUtils.hasText(goal.textValue())) {
                    goals.add(goal.textValue().trim());
                }
            }
            return goals.toString();
        } catch (JsonProcessingException ignored) {
            // 与卡片预览一致，历史文本无法解析时保留原文。
            return value;
        }
    }
}

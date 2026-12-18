package com.hwz.recommendation.service;

import com.hwz.admin.service.AdminAccessService;
import com.hwz.common.entity.User;
import com.hwz.personalized.service.KnowledgeMasteryQueryService;
import lombok.RequiredArgsConstructor;
import lombok.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** 从学生学情页使用的掌握度明细中提取优先补强的知识点。 */
@Service
@RequiredArgsConstructor
public class WeakPointService {
    private final AdminAccessService accessService;
    private final KnowledgeMasteryQueryService masteryQuery;

    public List<WeakPoint> getMyWeakPoints() {
        User student = accessService.requireUser();
        if (student.getRole() != User.Role.USER) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "仅学生可以查询个人薄弱知识点");
        }

        // 汇总中的 weakKnowledgePointNames 只含高风险，明细还提供中风险和知识点描述。
        Map<String, Object> mastery = masteryQuery.getStudentMastery(student.getId());
        Object rawRows = mastery == null ? null : mastery.get("data");
        if (!(rawRows instanceof List)) {
            return Collections.emptyList();
        }

        List<WeakPoint> points = new ArrayList<>();
        for (Object item : (List<?>) rawRows) {
            if (!(item instanceof Map)) {
                continue;
            }
            Map<?, ?> row = (Map<?, ?>) item;
            String riskLevel = toText(row.get("riskLevel"));
            if (!"HIGH".equals(riskLevel) && !"MEDIUM".equals(riskLevel)) {
                continue;
            }
            Long id = toLong(row.get("knowledgePointId"));
            BigDecimal masteryScore = toDecimal(row.get("masteryScore"));
            if (id == null || masteryScore == null) {
                continue;
            }
            points.add(new WeakPoint(id, toText(row.get("knowledgePointName")),
                    toText(row.get("description")), masteryScore, riskLevel));
        }

        // 与 MyKnowledgeMastery.vue 一致。同风险同分时保留原查询的知识点顺序。
        return points.stream()
                .sorted(Comparator.comparingInt((WeakPoint point) -> "HIGH".equals(point.riskLevel) ? 0 : 1)
                        .thenComparing(WeakPoint::getMasteryScore))
                .limit(3)
                .collect(Collectors.toList());
    }

    private static String toText(Object value) {
        return value == null ? null : value.toString();
    }

    private static Long toLong(Object value) {
        if (value instanceof Number) {
            return ((Number) value).longValue();
        }
        if (value instanceof CharSequence) {
            try {
                return Long.valueOf(value.toString().trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private static BigDecimal toDecimal(Object value) {
        if (value instanceof BigDecimal) {
            return (BigDecimal) value;
        }
        if (value instanceof Number || value instanceof CharSequence) {
            try {
                return new BigDecimal(value.toString().trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    @Value
    public static class WeakPoint {
        Long knowledgePointId;
        String knowledgePointName;
        String description;
        BigDecimal masteryScore;
        String riskLevel;
    }
}

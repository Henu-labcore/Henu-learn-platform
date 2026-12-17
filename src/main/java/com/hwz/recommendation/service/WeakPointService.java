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
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = (List<Map<String, Object>>)
                masteryQuery.getStudentMastery(student.getId()).get("data");

        // 与 MyKnowledgeMastery.vue 一致。同风险同分时保留原查询的知识点顺序。
        return rows.stream()
                .filter(row -> "HIGH".equals(row.get("riskLevel")) || "MEDIUM".equals(row.get("riskLevel")))
                .map(row -> new WeakPoint(
                        (Long) row.get("knowledgePointId"),
                        (String) row.get("knowledgePointName"),
                        (String) row.get("description"),
                        (BigDecimal) row.get("masteryScore"),
                        (String) row.get("riskLevel")))
                .sorted(Comparator.comparingInt((WeakPoint point) -> "HIGH".equals(point.riskLevel) ? 0 : 1)
                        .thenComparing(WeakPoint::getMasteryScore))
                .limit(3)
                .collect(Collectors.toList());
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

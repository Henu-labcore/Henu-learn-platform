package com.hwz.recommendation.service;

import com.hwz.common.context.BaseContext;
import com.hwz.personalized.service.KnowledgeMasteryQueryService;
import com.hwz.recommendation.service.PersonalizedRecommendationService.Recommendation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;

/** 本地课程库只读联调。对照组仅在内存中替换掌握度明细。 */
@EnabledIfSystemProperty(named = "recommendation.live", matches = "true")
@SpringJUnitConfig({PublishedCardLiveTest.Config.class, WeakPointLiveTest.Config.class,
        PersonalizedRecommendationService.class})
@TestPropertySource(locations = "classpath:application.properties",
        properties = "spring.datasource.hikari.read-only=true")
class PersonalizedRecommendationLiveTest {
    @Autowired private JdbcTemplate db;
    @Autowired private PersonalizedRecommendationService service;
    @SpyBean private KnowledgeMasteryQueryService mastery;

    @BeforeEach
    void login() {
        BaseContext.setCurrentId(db.queryForObject(
                "SELECT user_id FROM sys_user WHERE role='USER' AND status='ACTIVE' ORDER BY user_id LIMIT 1",
                Long.class));
    }

    @AfterEach
    void logout() {
        BaseContext.clear();
    }

    @Test
    void usesStoredMasteryWithoutRecalculation() {
        Integer count = db.queryForObject("SELECT COUNT(*) FROM student_knowledge_mastery "
                + "WHERE student_id=? AND risk_level IN ('HIGH','MEDIUM')", Integer.class, BaseContext.getCurrentId());
        List<Recommendation> result = service.recommendForCurrentStudent();
        System.out.printf("Personalized stored weak=%d returned=%d%n", count, result.size());
        if (count == 0) {
            assertThat(result).isEmpty();
        } else {
            assertThat(result).hasSizeLessThanOrEqualTo(3);
        }
    }

    @Test
    void swappingOnlyMasteryReversesTheFirstTwoCards() {
        List<Recommendation> promptFirst = simulate(20, 50);
        List<Recommendation> toolsFirst = simulate(50, 20);
        assertThat(promptFirst).extracting(Recommendation::getItemPk).startsWith(53L, 54L);
        assertThat(toolsFirst).extracting(Recommendation::getItemPk).startsWith(54L, 53L);
        assertThat(promptFirst.get(0).getReason()).contains("Prompt工程", "20%");
        assertThat(toolsFirst.get(0).getReason()).contains("工具调用与任务执行", "20%");
    }

    private List<Recommendation> simulate(int prompt, int tools) {
        List<Map<String, Object>> rows = Arrays.asList(topic("Prompt工程", prompt), topic("工具调用与任务执行", tools));
        doReturn(Collections.singletonMap("data", rows)).when(mastery).getStudentMastery(BaseContext.getCurrentId());
        long start = System.nanoTime();
        List<Recommendation> result = service.recommendForCurrentStudent();
        long elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        System.out.printf("Personalized prompt=%d tools=%d elapsed=%d ms%n", prompt, tools, elapsed);
        for (Recommendation r : result) {
            System.out.printf("Personalized id=%d semantic=%.5f priority=%.5f%n",
                    r.getItemPk(), r.getSemanticScore(), r.getPriorityScore());
        }
        return result;
    }

    private Map<String, Object> topic(String name, int score) {
        Map<String, Object> row = db.queryForMap("SELECT knowledge_point_id AS knowledgePointId, "
                + "name AS knowledgePointName, description FROM knowledge_point WHERE name=?", name);
        row.put("masteryScore", BigDecimal.valueOf(score));
        row.put("riskLevel", "HIGH");
        return row;
    }
}

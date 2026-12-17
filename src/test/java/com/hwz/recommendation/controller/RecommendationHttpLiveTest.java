package com.hwz.recommendation.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.hwz.admin.service.AdminAccessService;
import com.hwz.common.GlobalExceptionHandler;
import com.hwz.common.auth.AccessTokenService;
import com.hwz.common.auth.DownloadTicketService;
import com.hwz.common.config.JacksonConfig;
import com.hwz.common.config.WebMvcConfig;
import com.hwz.common.filter.AuthContextFilter;
import com.hwz.common.mapper.UserMapper;
import com.hwz.personalized.service.KnowledgeMasteryQueryService;
import com.hwz.recommendation.client.DynamicBgeClient;
import com.hwz.recommendation.service.PersonalizedRecommendationService;
import com.hwz.recommendation.service.PublishedCardService;
import com.hwz.recommendation.service.WeakPointService;
import com.hwz.user.mapper.LearningItemMapper;
import org.apache.ibatis.annotations.Mapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/** 使用本地 rec58 演示数据和动态 BGE，独立端口只读验证真实 HTTP 请求。 */
@EnabledIfSystemProperty(named = "recommendation.http.live", matches = "true")
@SpringBootTest(classes = RecommendationHttpLiveTest.Config.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"server.address=127.0.0.1", "spring.datasource.hikari.read-only=true",
                "spring.sql.init.mode=never", "labcore.auth.access-token-secret=${random.uuid}"})
class RecommendationHttpLiveTest {
    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @MapperScan(basePackageClasses = {UserMapper.class, LearningItemMapper.class}, annotationClass = Mapper.class)
    @Import({WebMvcConfig.class, JacksonConfig.class, GlobalExceptionHandler.class, AuthContextFilter.class,
            AccessTokenService.class, DownloadTicketService.class, AdminAccessService.class,
            KnowledgeMasteryQueryService.class, WeakPointService.class, PublishedCardService.class,
            DynamicBgeClient.class, PersonalizedRecommendationService.class, RecommendationController.class})
    static class Config {}

    @Autowired private JdbcTemplate db;
    @Autowired private TestRestTemplate http;
    @Autowired private AccessTokenService tokens;

    @ParameterizedTest
    @CsvSource({"rec58_01,53,40", "rec58_02,54,40", "rec58_03,1,40", "rec58_04,18,40", "rec58_05,11,20"})
    void returnsOnlyCurrentStudentsRecommendations(String username, long firstId, int mastery) {
        Long id = db.queryForObject("SELECT user_id FROM sys_user WHERE username=?", Long.class, username);
        ResponseEntity<JsonNode> response = get(id);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode body = response.getBody();
        assertThat(body.path("success").asBoolean()).isTrue();
        JsonNode cards = body.path("data");
        assertThat(cards.size()).isBetween(1, 3);
        assertThat(cards.get(0).path("itemPk").asLong()).isEqualTo(firstId);
        assertThat(cards.get(0).path("masteryScore").asInt()).isEqualTo(mastery);
        for (JsonNode card : cards) {
            long item = card.path("itemPk").asLong();
            assertThat(card.path("title").asText()).isEqualTo(db.queryForObject(
                    "SELECT title FROM learning_item WHERE item_pk=? AND status='PUBLISHED'", String.class, item));
            assertThat(card.path("learningPath").asText()).isEqualTo("/learning/item/" + item);
            assertThat(card.path("reason").asText()).contains(card.path("knowledgePointName").asText());
            System.out.printf("REC58 %s item=%d score=%.4f%n", username, item, card.path("priorityScore").asDouble());
        }
    }

    @Test
    void rejectsAdmin() {
        Long id = db.queryForObject("SELECT user_id FROM sys_user WHERE role='ADMIN' LIMIT 1", Long.class);
        assertThat(get(id).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    private ResponseEntity<JsonNode> get(Long id) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(tokens.issue(id));
        // 添加无关的 studentId 参数，确认调用者无法通过它切换目标学生。
        return http.exchange("/api/recommendation/me?studentId=0", HttpMethod.GET,
                new HttpEntity<Void>(headers), JsonNode.class);
    }
}

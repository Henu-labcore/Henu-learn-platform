package com.hwz.recommendation.controller;

import com.hwz.common.auth.AccessTokenService;
import com.hwz.common.auth.DownloadTicketService;
import com.hwz.common.config.CorsOriginSupport;
import com.hwz.recommendation.service.PersonalizedRecommendationService;
import com.hwz.recommendation.service.PersonalizedRecommendationService.Recommendation;
import com.hwz.user.entity.LearningItem;
import com.hwz.user.mapper.LearningItemMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.client.ResourceAccessException;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Collections;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(RecommendationController.class)
@Import(CorsOriginSupport.class)
class RecommendationControllerTest {
    private static final String PATH = "/api/recommendation/me";
    @Autowired private MockMvc mvc;
    @MockBean private AccessTokenService tokens;
    @MockBean private DownloadTicketService tickets;
    @MockBean private PersonalizedRecommendationService service;
    @MockBean private LearningItemMapper items;

    @BeforeEach
    void setUp() {
        when(tokens.verifyAndGetUserId("Bearer test")).thenReturn(3L);
    }

    @Test
    void requiresLogin() throws Exception {
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
        verifyNoInteractions(service, items);
    }

    @Test
    void returnsFlatCardsInRankOrderAndOmitsWithdrawnItems() throws Exception {
        when(service.recommendForCurrentStudent()).thenReturn(Arrays.asList(
                ranked(12L, 0.94), ranked(13L, 0.92), ranked(11L, 0.85)));
        when(items.selectList(any())).thenReturn(Arrays.asList(
                LearningItem.builder().itemPk(11L).title("综述").build(),
                LearningItem.builder().itemPk(12L).title("频域水印").summary("DCT").difficulty("中级")
                        .duration("30分钟").authorId(7L).build()));
        mvc.perform(get(PATH).header("Authorization", "Bearer test"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].itemPk").value(12))
                .andExpect(jsonPath("$.data[0].title").value("频域水印"))
                .andExpect(jsonPath("$.data[0].summary").value("DCT"))
                .andExpect(jsonPath("$.data[0].difficulty").value("中级"))
                .andExpect(jsonPath("$.data[0].duration").value("30分钟"))
                .andExpect(jsonPath("$.data[0].learningPath").value("/learning/item/12"))
                .andExpect(jsonPath("$.data[0].reason").isNotEmpty())
                .andExpect(jsonPath("$.data[0].masteryScore").value(40))
                .andExpect(jsonPath("$.data[0].authorId").doesNotExist())
                .andExpect(jsonPath("$.data[1].itemPk").value(11));
    }

    @Test
    void emptyRecommendationsAreSuccessful() throws Exception {
        when(service.recommendForCurrentStudent()).thenReturn(Collections.emptyList());
        mvc.perform(get(PATH).header("Authorization", "Bearer test"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data").isArray()).andExpect(jsonPath("$.data").isEmpty());
        verifyNoInteractions(items);
    }

    @Test
    void modelFailureIsDifferentFromEmptyRecommendations() throws Exception {
        when(service.recommendForCurrentStudent()).thenThrow(new ResourceAccessException("internal address"));
        mvc.perform(get(PATH).header("Authorization", "Bearer test"))
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("推荐服务暂时不可用，请稍后重试"));
        verifyNoInteractions(items);
    }

    private Recommendation ranked(long id, double score) {
        return new Recommendation(id, 10L, "数字水印技术", BigDecimal.valueOf(40), "HIGH", score, score * 0.6);
    }
}

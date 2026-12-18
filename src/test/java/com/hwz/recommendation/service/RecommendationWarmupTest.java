package com.hwz.recommendation.service;

import com.hwz.recommendation.dto.CardDocument;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.client.RestClientException;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class RecommendationWarmupTest {
    private final PublishedCardService cards = mock(PublishedCardService.class);
    private final SemanticScoreCache cache = mock(SemanticScoreCache.class);
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);

    @Test
    void warmsEveryActiveKnowledgePointWithPublishedCards() {
        List<CardDocument> docs = Collections.singletonList(new CardDocument(1L, "卡片"));
        when(cards.loadPublished()).thenReturn(docs);
        when(jdbc.queryForList(anyString())).thenReturn(Arrays.asList(
                row("数字水印技术", "掌握数字水印综述"), row("Prompt工程", null)));
        new RecommendationWarmup(cards, cache, jdbc, true).warmUp();
        verify(cache).rank("数字水印技术。掌握数字水印综述", docs);
        verify(cache).rank("Prompt工程", docs);
    }

    @Test
    void stopsQuietlyWhenModelIsUnavailable() {
        when(cards.loadPublished()).thenReturn(Collections.singletonList(new CardDocument(1L, "卡片")));
        when(jdbc.queryForList(anyString())).thenReturn(Arrays.asList(
                row("数字水印技术", null), row("Prompt工程", null)));
        when(cache.rank(anyString(), anyList())).thenThrow(new RestClientException("模型不可用"));
        RecommendationWarmup warmup = new RecommendationWarmup(cards, cache, jdbc, true);
        assertThatCode(warmup::warmUp).doesNotThrowAnyException();
        verify(cache, times(1)).rank(anyString(), anyList());
    }

    @Test
    void skipsWhenNoCardsOrDisabled() {
        when(cards.loadPublished()).thenReturn(Collections.emptyList());
        RecommendationWarmup warmup = new RecommendationWarmup(cards, cache, jdbc, true);
        warmup.warmUp();
        verifyNoInteractions(jdbc, cache);

        RecommendationWarmup disabled = new RecommendationWarmup(cards, cache, jdbc, false);
        disabled.onReady();
        verifyNoInteractions(jdbc, cache);
    }

    private Map<String, Object> row(String name, String description) {
        Map<String, Object> row = new HashMap<>();
        row.put("name", name);
        row.put("description", description);
        return row;
    }
}

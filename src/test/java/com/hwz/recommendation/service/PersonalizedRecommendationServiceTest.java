package com.hwz.recommendation.service;

import com.hwz.recommendation.client.BgeRerankerClient.CardScore;
import com.hwz.recommendation.client.DynamicBgeClient;
import com.hwz.recommendation.dto.CardDocument;
import com.hwz.recommendation.service.PersonalizedRecommendationService.Recommendation;
import com.hwz.recommendation.service.WeakPointService.WeakPoint;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.web.client.RestClientException;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class PersonalizedRecommendationServiceTest {
    private final WeakPointService points = mock(WeakPointService.class);
    private final PublishedCardService cards = mock(PublishedCardService.class);
    private final DynamicBgeClient bge = mock(DynamicBgeClient.class);
    private final PersonalizedRecommendationService service =
            new PersonalizedRecommendationService(points, cards, bge, 0.5);

    @Test
    void skipsLookupAndInferenceWhenNoWeakPoints() {
        when(points.getMyWeakPoints()).thenReturn(Collections.emptyList());
        assertThat(service.recommendForCurrentStudent()).isEmpty();
        verifyNoInteractions(cards, bge);
    }

    @Test
    void skipsInferenceForEmptyCatalog() {
        when(points.getMyWeakPoints()).thenReturn(Collections.singletonList(point(1, "水印", 30)));
        when(cards.loadPublished()).thenReturn(Collections.emptyList());
        assertThat(service.recommendForCurrentStudent()).isEmpty();
        verifyNoInteractions(bge);
    }

    @Test
    void keepsHighestWeightedMatchAndItsReasonForEachCard() {
        List<CardDocument> docs = catalog(2);
        when(points.getMyWeakPoints()).thenReturn(Arrays.asList(point(1, "提示词", 20), point(2, "工具", 50)));
        when(bge.rank("提示词", docs)).thenReturn(Arrays.asList(score(1, 0.65), score(2, 0.52)));
        when(bge.rank("工具", docs)).thenReturn(Arrays.asList(score(2, 0.96), score(1, 0.94)));
        List<Recommendation> result = service.recommendForCurrentStudent();
        assertThat(result).extracting(Recommendation::getItemPk).containsExactly(1L, 2L);
        assertThat(result).extracting(Recommendation::getKnowledgePointId).containsExactly(1L, 2L);
        assertThat(result.get(0).getPriorityScore()).isCloseTo(0.52, within(1e-9));
        assertThat(result.get(0).getSemanticScore()).isEqualTo(0.65);
        assertThat(result.get(1).getReason()).contains("工具", "50%");
        verify(cards).loadPublished();
    }

    @Test
    void filtersBeforeWeightingAndDoesNotPadWithUnrelatedCards() {
        List<CardDocument> docs = catalog(2);
        when(points.getMyWeakPoints()).thenReturn(Collections.singletonList(point(1, "水印", 30)));
        when(bge.rank("水印", docs)).thenReturn(Arrays.asList(score(1, 0.5), score(2, 0.499)));
        assertThat(service.recommendForCurrentStudent()).extracting(Recommendation::getItemPk).containsExactly(1L);
        PersonalizedRecommendationService strict = new PersonalizedRecommendationService(points, cards, bge, 0.6);
        assertThat(strict.recommendForCurrentStudent()).isEmpty();
    }

    @Test
    void limitsToThreeWithStableTiesAndKeepsZeroMastery() {
        List<CardDocument> docs = catalog(4);
        when(points.getMyWeakPoints()).thenReturn(Collections.singletonList(point(1, "水印", 0)));
        when(bge.rank("水印", docs)).thenReturn(Arrays.asList(
                score(4, 0.9), score(3, 0.8), score(2, 0.8), score(1, 0.8)));
        assertThat(service.recommendForCurrentStudent()).extracting(Recommendation::getItemPk)
                .containsExactly(4L, 1L, 2L);
    }

    @Test
    void sendsOnlyTopicTextAndTruncatesAtCodePointBoundary() {
        List<CardDocument> docs = catalog(1);
        String description = String.join("", Collections.nCopies(250, "🌙"));
        when(points.getMyWeakPoints()).thenReturn(Collections.singletonList(
                new WeakPoint(9L, "月球", description, BigDecimal.TEN, "HIGH")));
        service.recommendForCurrentStudent();
        ArgumentCaptor<String> query = ArgumentCaptor.forClass(String.class);
        verify(bge).rank(query.capture(), eq(docs));
        assertThat(query.getValue()).isEqualTo("月球。" + description.substring(0, 237 * 2));
    }

    @Test
    void doesNotReturnPartialRankingsWhenSecondInferenceFails() {
        List<CardDocument> docs = catalog(1);
        when(points.getMyWeakPoints()).thenReturn(Arrays.asList(point(1, "提示词", 20), point(2, "工具", 50)));
        when(bge.rank("提示词", docs)).thenReturn(Collections.singletonList(score(1, 0.88)));
        when(bge.rank("工具", docs)).thenThrow(new RestClientException("模型暂不可用"));
        assertThrows(RestClientException.class, service::recommendForCurrentStudent);
    }

    private List<CardDocument> catalog(int size) {
        List<CardDocument> docs = new java.util.ArrayList<>();
        for (long id = 1; id <= size; id++) {
            docs.add(new CardDocument(id, "卡片" + id));
        }
        when(cards.loadPublished()).thenReturn(docs);
        return docs;
    }

    private WeakPoint point(long id, String name, int mastery) {
        return new WeakPoint(id, name, null, BigDecimal.valueOf(mastery), "HIGH");
    }

    private CardScore score(long id, double value) {
        CardScore result = new CardScore();
        result.setItemPk(id);
        result.setScore(value);
        return result;
    }
}

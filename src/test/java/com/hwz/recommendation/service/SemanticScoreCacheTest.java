package com.hwz.recommendation.service;

import com.hwz.recommendation.client.BgeRerankerClient.CardScore;
import com.hwz.recommendation.client.DynamicBgeClient;
import com.hwz.recommendation.dto.CardDocument;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class SemanticScoreCacheTest {
    private final DynamicBgeClient bge = mock(DynamicBgeClient.class);
    private final AtomicLong now = new AtomicLong(1_000_000L);

    private SemanticScoreCache cache(long ttlMinutes) {
        return new SemanticScoreCache(bge, ttlMinutes, 200, "bge-reranker-v2-m3", now::get);
    }

    @Test
    void reusesScoreForSameQueryAndCatalog() {
        List<CardDocument> docs = catalog("水印");
        when(bge.rank("水印", docs)).thenReturn(scores(1, 0.9, 2, 0.7));
        SemanticScoreCache cache = cache(60);
        assertThat(cache.rank("水印", docs)).extracting(CardScore::getItemPk).containsExactly(1L, 2L);
        assertThat(cache.rank("水印", docs)).extracting(CardScore::getItemPk).containsExactly(1L, 2L);
        verify(bge, times(1)).rank("水印", docs);
    }

    @Test
    void ignoresCatalogOrderWhenBuildingCacheKey() {
        List<CardDocument> docs = catalog("水印");
        List<CardDocument> reversed = new ArrayList<>(docs);
        Collections.reverse(reversed);
        when(bge.rank(eq("水印"), anyList())).thenReturn(scores(1, 0.9, 2, 0.7));
        SemanticScoreCache cache = cache(60);
        cache.rank("水印", docs);
        cache.rank("水印", reversed);
        verify(bge, times(1)).rank(eq("水印"), anyList());
    }

    @Test
    void recomputesWhenCardTextOrQueryChanges() {
        List<CardDocument> first = catalog("水印");
        List<CardDocument> edited = Collections.singletonList(new CardDocument(1L, "数字水印综述"));
        when(bge.rank(eq("水印"), anyList())).thenReturn(scores(1, 0.9));
        when(bge.rank(eq("提示词"), anyList())).thenReturn(scores(1, 0.4));
        SemanticScoreCache cache = cache(60);
        cache.rank("水印", first);
        cache.rank("水印", edited);
        cache.rank("提示词", edited);
        verify(bge, times(2)).rank(eq("水印"), anyList());
        verify(bge, times(1)).rank(eq("提示词"), anyList());
        verify(bge, times(3)).rank(anyString(), anyList());
    }

    @Test
    void recomputesAfterTtlExpires() {
        List<CardDocument> docs = catalog("水印");
        when(bge.rank("水印", docs)).thenReturn(scores(1, 0.9));
        SemanticScoreCache cache = cache(1);
        cache.rank("水印", docs);
        now.addAndGet(59_999L);
        cache.rank("水印", docs);
        verify(bge, times(1)).rank("水印", docs);
        now.addAndGet(1L);
        cache.rank("水印", docs);
        verify(bge, times(2)).rank("水印", docs);
    }

    @Test
    void bypassesCacheWhenTtlIsZero() {
        List<CardDocument> docs = catalog("水印");
        when(bge.rank("水印", docs)).thenReturn(scores(1, 0.9));
        SemanticScoreCache cache = cache(0);
        cache.rank("水印", docs);
        cache.rank("水印", docs);
        verify(bge, times(2)).rank("水印", docs);
    }

    @Test
    void passesInvalidOrEmptyInputToClient() {
        List<CardDocument> invalid = Collections.singletonList(new CardDocument(1L, ""));
        when(bge.rank(eq(""), anyList())).thenReturn(Collections.emptyList());
        when(bge.rank(eq("水印"), anyList())).thenReturn(Collections.emptyList());
        SemanticScoreCache cache = cache(60);
        cache.rank("水印", Collections.emptyList());
        cache.rank("", invalid);
        cache.rank("", invalid);
        verify(bge, times(2)).rank(eq(""), anyList());
    }

    @Test
    void evictsEarliestExpiringEntriesWhenCapacityReached() {
        SemanticScoreCache cache = new SemanticScoreCache(bge, 60, 2, "bge-reranker-v2-m3", now::get);
        List<CardDocument> docs = catalog("水印");
        when(bge.rank(eq("q1"), anyList())).thenReturn(scores(1, 0.9));
        when(bge.rank(eq("q2"), anyList())).thenReturn(scores(1, 0.9));
        when(bge.rank(eq("q3"), anyList())).thenReturn(scores(1, 0.9));
        now.set(1_000_000L);
        cache.rank("q1", docs);
        now.set(1_001_000L);
        cache.rank("q2", docs);
        now.set(1_002_000L);
        cache.rank("q3", docs);
        cache.rank("q3", docs);
        verify(bge, times(1)).rank(eq("q3"), anyList());
        cache.rank("q1", docs);
        verify(bge, times(2)).rank(eq("q1"), anyList());
    }

    @Test
    void concurrentMissesShareSingleModelCall() throws Exception {
        List<CardDocument> docs = catalog("水印");
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        when(bge.rank("水印", docs)).thenAnswer(invocation -> {
            entered.countDown();
            release.await(5, TimeUnit.SECONDS);
            return scores(1, 0.9, 2, 0.7);
        });
        SemanticScoreCache cache = cache(60);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<List<CardScore>> first = pool.submit(() -> cache.rank("水印", docs));
            assertThat(entered.await(2, TimeUnit.SECONDS)).isTrue();
            Future<List<CardScore>> second = pool.submit(() -> cache.rank("水印", docs));
            Thread.sleep(150);
            release.countDown();
            assertThat(first.get(5, TimeUnit.SECONDS)).extracting(CardScore::getItemPk).containsExactly(1L, 2L);
            assertThat(second.get(5, TimeUnit.SECONDS)).extracting(CardScore::getItemPk).containsExactly(1L, 2L);
            verify(bge, times(1)).rank("水印", docs);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void rejectsInvalidSettings() {
        assertThatThrownBy(() -> new SemanticScoreCache(bge, -1, 10, "v", now::get))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SemanticScoreCache(bge, 10, 0, "v", now::get))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SemanticScoreCache(bge, 10, 10, " ", now::get))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private List<CardDocument> catalog(String text) {
        return Arrays.asList(new CardDocument(1L, text + "1"), new CardDocument(2L, text + "2"));
    }

    private List<CardScore> scores(long id, double value) {
        CardScore score = new CardScore();
        score.setItemPk(id);
        score.setScore(value);
        return Collections.singletonList(score);
    }

    private List<CardScore> scores(long id1, double v1, long id2, double v2) {
        CardScore first = new CardScore();
        first.setItemPk(id1);
        first.setScore(v1);
        CardScore second = new CardScore();
        second.setItemPk(id2);
        second.setScore(v2);
        return Arrays.asList(first, second);
    }
}

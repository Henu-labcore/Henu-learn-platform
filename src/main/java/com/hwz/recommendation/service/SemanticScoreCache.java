package com.hwz.recommendation.service;

import com.hwz.recommendation.client.BgeRerankerClient.CardScore;
import com.hwz.recommendation.client.DynamicBgeClient;
import com.hwz.recommendation.dto.CardDocument;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * 按“知识点文本 + 卡片内容 + 模型版本”缓存语义分。
 * 学生掌握度与推荐优先级不缓存，仍由每次请求实时计算。
 */
@Component
public class SemanticScoreCache {
    private final DynamicBgeClient bge;
    private final long ttlMillis;
    private final int maxEntries;
    private final String modelVersion;
    private final LongSupplier nowMillis;
    private final Map<String, CacheEntry> cache = new ConcurrentHashMap<>();
    private final Map<String, CompletableFuture<List<CardScore>>> inFlight = new ConcurrentHashMap<>();

    @Autowired
    public SemanticScoreCache(DynamicBgeClient bge,
                              @Value("${labcore.recommendation.semantic-cache-ttl-minutes:360}") long ttlMinutes,
                              @Value("${labcore.recommendation.semantic-cache-max-entries:200}") int maxEntries,
                              @Value("${labcore.recommendation.model-version:bge-reranker-v2-m3}") String modelVersion) {
        this(bge, ttlMinutes, maxEntries, modelVersion, System::currentTimeMillis);
    }

    SemanticScoreCache(DynamicBgeClient bge, long ttlMinutes, int maxEntries,
                       String modelVersion, LongSupplier nowMillis) {
        if (ttlMinutes < 0) {
            throw new IllegalArgumentException("语义分缓存时间不能小于 0");
        }
        if (maxEntries < 1) {
            throw new IllegalArgumentException("语义分缓存容量至少为 1");
        }
        if (!StringUtils.hasText(modelVersion)) {
            throw new IllegalArgumentException("模型版本不能为空");
        }
        this.bge = bge;
        this.ttlMillis = ttlMinutes * 60_000L;
        this.maxEntries = maxEntries;
        this.modelVersion = modelVersion;
        this.nowMillis = nowMillis;
    }

    public List<CardScore> rank(String query, List<CardDocument> documents) {
        if (ttlMillis <= 0) {
            return bge.rank(query, documents);
        }
        String key = buildKey(query, documents);
        if (key == null) {
            return bge.rank(query, documents);
        }
        List<CardScore> cached = lookup(key);
        if (cached != null) {
            return cached;
        }
        // 同一 key 的并发未命中只让第一个请求计算，其余等待同一结果。
        CompletableFuture<List<CardScore>> leader = new CompletableFuture<>();
        CompletableFuture<List<CardScore>> running = inFlight.putIfAbsent(key, leader);
        if (running != null) {
            return await(running);
        }
        try {
            cached = lookup(key);
            if (cached != null) {
                leader.complete(cached);
                return cached;
            }
            List<CardScore> scores = Collections.unmodifiableList(new ArrayList<>(bge.rank(query, documents)));
            long now = nowMillis.getAsLong();
            cache.put(key, new CacheEntry(scores, now + ttlMillis));
            evict(now);
            leader.complete(scores);
            return scores;
        } catch (RuntimeException | Error failure) {
            leader.completeExceptionally(failure);
            throw failure;
        } finally {
            inFlight.remove(key, leader);
        }
    }

    private List<CardScore> lookup(String key) {
        CacheEntry entry = cache.get(key);
        return entry != null && entry.expiresAt > nowMillis.getAsLong() ? entry.scores : null;
    }

    private List<CardScore> await(CompletableFuture<List<CardScore>> future) {
        try {
            return future.join();
        } catch (CompletionException failure) {
            Throwable cause = failure.getCause();
            if (cause instanceof RuntimeException) {
                throw (RuntimeException) cause;
            }
            if (cause instanceof Error) {
                throw (Error) cause;
            }
            throw failure;
        }
    }

    private String buildKey(String query, List<CardDocument> documents) {
        if (!StringUtils.hasText(query) || documents == null || documents.isEmpty()) {
            return null;
        }
        List<String> entries = new ArrayList<>(documents.size());
        for (CardDocument doc : documents) {
            if (doc == null || doc.getItemPk() == null || doc.getText() == null) {
                return null;
            }
            entries.add(doc.getItemPk() + "\u0000" + doc.getText());
        }
        // 文档顺序不影响分数，排序后再参与摘要。
        Collections.sort(entries);
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(modelVersion.getBytes(StandardCharsets.UTF_8));
            digest.update((byte) '\n');
            digest.update(query.getBytes(StandardCharsets.UTF_8));
            for (String entry : entries) {
                digest.update((byte) '\n');
                digest.update(entry.getBytes(StandardCharsets.UTF_8));
            }
            return toHex(digest.digest());
        } catch (NoSuchAlgorithmException unavailable) {
            return null;
        }
    }

    private String toHex(byte[] bytes) {
        StringBuilder hex = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            hex.append(Character.forDigit((b >> 4) & 0xF, 16));
            hex.append(Character.forDigit(b & 0xF, 16));
        }
        return hex.toString();
    }

    private void evict(long now) {
        cache.entrySet().removeIf(entry -> entry.getValue().expiresAt <= now);
        if (cache.size() <= maxEntries) {
            return;
        }
        List<Map.Entry<String, CacheEntry>> entries = new ArrayList<>(cache.entrySet());
        entries.sort(Comparator.comparingLong(entry -> entry.getValue().expiresAt));
        int excess = cache.size() - maxEntries;
        for (int i = 0; i < excess && i < entries.size(); i++) {
            cache.remove(entries.get(i).getKey(), entries.get(i).getValue());
        }
    }

    private static final class CacheEntry {
        final List<CardScore> scores;
        final long expiresAt;

        CacheEntry(List<CardScore> scores, long expiresAt) {
            this.scores = scores;
            this.expiresAt = expiresAt;
        }
    }
}

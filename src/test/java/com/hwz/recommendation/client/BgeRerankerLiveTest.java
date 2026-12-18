package com.hwz.recommendation.client;

import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.web.client.RestTemplateAutoConfiguration;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import java.util.Comparator;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** 仅在显式指定 -Dbge.live=true 时验证本地 12 张卡片快照。 */
@EnabledIfSystemProperty(named = "bge.live", matches = "true")
@SpringJUnitConfig({RestTemplateAutoConfiguration.class, BgeRerankerClient.class})
class BgeRerankerLiveTest {
    @Autowired private BgeRerankerClient client;

    @ParameterizedTest
    @CsvSource({
            "53,Prompt工程。掌握提示词结构设计、上下文组织、约束表达、输出格式控制与提示词效果评估。",
            "54,工具调用与任务执行。掌握智能体工具注册、参数构造、工具选择、调用结果处理和失败重试机制。",
            "11,数字水印技术。掌握数字水印综述、频域水印系统实现（DCT+DWT）与综合应用流程。"
    })
    void ranksSnapshotForKnownTopic(long expectedId, String topic) {
        long start = System.nanoTime();
        List<BgeRerankerClient.CardScore> cards = client.rank(topic, 12);
        long millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        assertThat(cards).hasSize(12)
                .isSortedAccordingTo(Comparator.comparing(BgeRerankerClient.CardScore::getScore).reversed());
        System.out.printf("BGE top3=%s elapsed=%d ms%n", cards.subList(0, 3), millis);
        assertThat(cards.get(0).getItemPk()).isEqualTo(expectedId);
    }
}

package com.hwz.recommendation.service;

import com.baomidou.mybatisplus.autoconfigure.MybatisPlusAutoConfiguration;
import com.hwz.common.config.JacksonConfig;
import com.hwz.recommendation.client.BgeRerankerClient.CardScore;
import com.hwz.recommendation.client.DynamicBgeClient;
import com.hwz.recommendation.dto.CardDocument;
import com.hwz.user.mapper.LearningItemMapper;
import org.apache.ibatis.annotations.Mapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.JdbcTemplateAutoConfiguration;
import org.springframework.boot.autoconfigure.web.client.RestTemplateAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** 使用本地 MySQL 和动态 BGE 服务，临时卡片仅存在于请求中。 */
@EnabledIfSystemProperty(named = "cards.live", matches = "true")
@SpringJUnitConfig(PublishedCardLiveTest.Config.class)
@TestPropertySource(locations = "classpath:application.properties",
        properties = "spring.datasource.hikari.read-only=true")
class PublishedCardLiveTest {
    @TestConfiguration
    @ImportAutoConfiguration({DataSourceAutoConfiguration.class, JdbcTemplateAutoConfiguration.class,
            MybatisPlusAutoConfiguration.class, RestTemplateAutoConfiguration.class})
    @MapperScan(basePackageClasses = LearningItemMapper.class, annotationClass = Mapper.class)
    @Import({JacksonConfig.class, PublishedCardService.class, DynamicBgeClient.class})
    static class Config {}

    @Autowired private JdbcTemplate db;
    @Autowired private PublishedCardService service;
    @Autowired private DynamicBgeClient client;

    @Test
    void scoresOnlyCurrentPublishedCardsAndAcceptsAnUnseenCard() {
        List<Long> ids = db.queryForList(
                "SELECT item_pk FROM learning_item WHERE status='PUBLISHED' ORDER BY item_pk", Long.class);
        List<CardDocument> cards = service.loadPublished();
        assertThat(cards).isNotEmpty().extracting(CardDocument::getItemPk).containsExactlyElementsOf(ids);
        long start = System.nanoTime();
        List<CardScore> ranked = client.rank("数字水印技术。掌握数字水印综述、频域水印系统实现（DCT+DWT）与综合应用流程。", cards);
        long elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        assertThat(ranked).extracting(CardScore::getItemPk).containsExactlyInAnyOrderElementsOf(ids);
        System.out.printf("Dynamic BGE count=%d first=%s elapsed=%d ms%n", cards.size(), ranked.get(0), elapsed);

        List<CardDocument> extended = new ArrayList<>(cards);
        long extraId = ids.get(ids.size() - 1) + 1;
        String astronomy = "天文观测。使用天文望远镜观测月球表面的环形山与月海。";
        extended.add(new CardDocument(extraId, astronomy));
        List<CardScore> updated = client.rank(astronomy, extended);
        assertThat(updated).hasSize(cards.size() + 1);
        assertThat(updated.get(0).getItemPk()).isEqualTo(extraId);
        System.out.printf("Dynamic BGE count=%d extra=%d first=%s%n", updated.size(), extraId, updated.get(0));

        List<CardScore> refreshed = client.rank(astronomy, service.loadPublished());
        assertThat(refreshed).extracting(CardScore::getItemPk).containsExactlyInAnyOrderElementsOf(ids);
    }
}

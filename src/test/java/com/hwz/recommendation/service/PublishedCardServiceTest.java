package com.hwz.recommendation.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hwz.recommendation.dto.CardDocument;
import com.hwz.user.entity.LearningItem;
import com.hwz.user.mapper.LearningItemMapper;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class PublishedCardServiceTest {
    private final LearningItemMapper items = mock(LearningItemMapper.class);
    private final PublishedCardService service = new PublishedCardService(items, new ObjectMapper());

    @Test
    void reReadsPublishedRowsAfterEditPublishAndRemoval() {
        LearningItem original = LearningItem.builder().itemPk(1L).title("旧标题").build();
        LearningItem edited = LearningItem.builder().itemPk(1L).title("新标题").build();
        LearningItem added = LearningItem.builder().itemPk(2L).title("新增卡片").build();
        when(items.selectList(any())).thenReturn(Collections.singletonList(original))
                .thenReturn(Arrays.asList(edited, added)).thenReturn(Collections.singletonList(added))
                .thenReturn(Collections.emptyList());
        assertThat(service.loadPublished()).containsExactly(new CardDocument(1L, "旧标题"));
        assertThat(service.loadPublished()).containsExactly(
                new CardDocument(1L, "新标题"), new CardDocument(2L, "新增卡片"));
        assertThat(service.loadPublished()).containsExactly(new CardDocument(2L, "新增卡片"));
        assertThat(service.loadPublished()).isEmpty();
    }

    @Test
    void normalizesObjectivesAndPreservesIdsForIdenticalTitles() {
        when(items.selectList(any())).thenReturn(Arrays.asList(
                LearningItem.builder().itemPk(1L).title("水印").summary("图像")
                        .objectives("[\"DCT\",null,\"DWT\"]").build(),
                LearningItem.builder().itemPk(2L).title("水印").objectives("\"频域\"").build(),
                LearningItem.builder().itemPk(3L).title("算法").objectives("纯文本").build(),
                LearningItem.builder().itemPk(4L).title(" ").build()));
        assertThat(service.loadPublished()).containsExactly(
                new CardDocument(1L, "水印。图像。DCT；DWT"),
                new CardDocument(2L, "水印。频域"),
                new CardDocument(3L, "算法。纯文本"));
    }
}

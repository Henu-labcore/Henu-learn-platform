package com.hwz.recommendation.client;

import com.hwz.recommendation.client.BgeRerankerClient.CardScore;
import com.hwz.recommendation.dto.CardDocument;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.client.RestClientTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClientException;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

@RestClientTest(value = DynamicBgeClient.class, properties = "labcore.bge.dynamic-url=http://bge.test/")
class DynamicBgeClientTest {
    @Autowired private DynamicBgeClient client;
    @Autowired private MockRestServiceServer server;

    @Test
    void postsAllDocumentsAndSortsAcrossBatches() {
        List<CardDocument> cards = LongStream.rangeClosed(1, 17)
                .mapToObj(id -> new CardDocument(id, "水印" + id)).collect(Collectors.toList());
        String first = LongStream.rangeClosed(1, 16).mapToObj(id -> "{\"itemPk\":" + id + ",\"score\":0.1}")
                .collect(Collectors.joining(",", "{\"results\":[", "]}"));
        server.expect(requestTo("http://bge.test/rerank")).andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.query").value("DCT+DWT"))
                .andExpect(jsonPath("$.documents.length()").value(16))
                .andRespond(withSuccess(first, MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://bge.test/rerank"))
                .andExpect(content().json("{\"query\":\"DCT+DWT\",\"documents\":[{\"itemPk\":17,\"text\":\"水印17\"}]}", true))
                .andRespond(withSuccess("{\"results\":[{\"itemPk\":17,\"score\":0.9}]}", MediaType.APPLICATION_JSON));
        List<CardScore> scores = client.rank("DCT+DWT", cards);
        assertThat(scores).hasSize(17);
        assertThat(scores.get(0).getItemPk()).isEqualTo(17L);
        server.verify();
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"results\":[]}", "{\"results\":[{\"itemPk\":99,\"score\":0.7}]}",
            "{\"results\":[{\"itemPk\":1,\"score\":1.1}]}"})
    void rejectsIncompleteForeignOrInvalidScores(String response) {
        server.expect(method(HttpMethod.POST)).andRespond(withSuccess(response, MediaType.APPLICATION_JSON));
        assertThrows(RestClientException.class, () -> client.rank("查询",
                Collections.singletonList(new CardDocument(1L, "卡片"))));
        server.verify();
    }

    @Test
    void skipsEmptyPoolAndRejectsDuplicateIdsBeforeHttp() {
        assertThat(client.rank("查询", Collections.emptyList())).isEmpty();
        CardDocument card = new CardDocument(1L, "卡片");
        assertThrows(IllegalArgumentException.class, () -> client.rank("查询", Arrays.asList(card, card)));
    }
}

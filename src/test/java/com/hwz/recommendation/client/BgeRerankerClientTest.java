package com.hwz.recommendation.client;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.client.RestClientTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClientException;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

@RestClientTest(value = BgeRerankerClient.class, properties = "labcore.bge.base-url=http://bge.test/")
class BgeRerankerClientTest {
    @Autowired private BgeRerankerClient client;
    @Autowired private MockRestServiceServer server;

    @Test
    void encodesQueryAndPreservesModelOrder() {
        server.expect(requestTo("http://bge.test/rank?q=%E6%B0%B4%E5%8D%B0%20DCT%2BDWT&k=2"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("{\"results\":[{\"itemPk\":12,\"score\":0.9,\"logit\":2.2},"
                        + "{\"itemPk\":11,\"score\":0.2}],\"rank_ms\":123}", MediaType.APPLICATION_JSON));
        List<BgeRerankerClient.CardScore> cards = client.rank("水印 DCT+DWT", 2);
        assertThat(cards).extracting(BgeRerankerClient.CardScore::getItemPk).containsExactly(12L, 11L);
        assertThat(cards).extracting(BgeRerankerClient.CardScore::getScore).containsExactly(0.9, 0.2);
        server.verify();
    }

    @Test
    void rejectsInvalidInputBeforeSending() {
        assertThrows(IllegalArgumentException.class, () -> client.rank(" ", 1));
        assertThrows(IllegalArgumentException.class, () -> client.rank(String.format("%241s", "a"), 1));
        assertThrows(IllegalArgumentException.class, () -> client.rank("水印", 0));
        assertThrows(IllegalArgumentException.class, () -> client.rank("水印", 13));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"results\":[]}",
            "{\"results\":[{\"itemPk\":1,\"score\":0.9},{\"itemPk\":1,\"score\":0.2}]}",
            "{\"results\":[{\"itemPk\":1,\"score\":1.1},{\"itemPk\":2,\"score\":0.2}]}"})
    void rejectsInvalidRankings(String body) {
        server.expect(method(HttpMethod.GET)).andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
        assertThrows(RestClientException.class, () -> client.rank("水印", 2));
        server.verify();
    }

    @Test
    void reportsServiceFailure() {
        server.expect(method(HttpMethod.GET)).andRespond(withServerError());
        assertThrows(RestClientException.class, () -> client.rank("水印", 1));
        server.verify();
    }
}

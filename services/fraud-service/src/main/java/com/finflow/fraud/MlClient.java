package com.finflow.fraud;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
class MlClient {
    record Score(double probability, boolean flagged) {}

    private final RestClient http;

    MlClient(@Value("${ml.url:http://localhost:8000}") String url) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(200));
        factory.setReadTimeout(Duration.ofMillis(500));
        http = RestClient.builder().baseUrl(url).requestFactory(factory).build();
    }

    /** Empty when the model cannot answer; the rules then decide on their own. */
    Optional<Score> score(BigDecimal amount, long velocity, boolean newPayee, int hour) {
        try {
            return Optional.ofNullable(http.post().uri("/score")
                    .body(Map.of("amount", amount, "transfers_last_minute", velocity, "new_payee", newPayee, "hour", hour))
                    .retrieve().body(Score.class));
        } catch (RestClientException e) {
            LoggerFactory.getLogger(getClass()).warn("ML service unavailable, rules only: {}", e.getMessage());
            return Optional.empty();
        }
    }
}

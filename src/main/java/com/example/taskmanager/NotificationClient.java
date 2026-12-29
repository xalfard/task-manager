package com.example.taskmanager;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

// notification-service'e giden senkron çağrı. İki koruması var:
//   timeout         -> yavaş servisi en fazla 1 sn bekle
//   circuit breaker -> sürekli başarısızsa hiç bekleme, isteği göndermeden fallback dön
@Component
public class NotificationClient {

    public record Notification(String message, String createdAt) {
    }

    public record Result(String source, List<Notification> notifications) {
    }

    private static final Logger log = LoggerFactory.getLogger(NotificationClient.class);

    private final RestClient http;
    private final CircuitBreaker breaker;

    public NotificationClient(RestClient.Builder builder, @Value("${notification.url}") String url) {
        var requests = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1)).build());
        requests.setReadTimeout(Duration.ofSeconds(1));
        this.http = builder.baseUrl(url).requestFactory(requests).build();

        this.breaker = CircuitBreaker.of("notification", CircuitBreakerConfig.custom()
                .slidingWindowSize(6)                             // son 6 çağrıya bak
                .minimumNumberOfCalls(4)                          // 4 çağrıdan önce karar verme
                .failureRateThreshold(50)                         // %50'si hatalıysa devreyi AÇ
                .waitDurationInOpenState(Duration.ofSeconds(10))  // 10 sn açık kal
                .permittedNumberOfCallsInHalfOpenState(2)         // sonra 2 deneme çağrısı yap
                .build());
        this.breaker.getEventPublisher()
                .onStateTransition(e -> log.warn("Circuit breaker: {}", e.getStateTransition()));
    }

    public Result forTask(long taskId) {
        try {
            List<Notification> body = breaker.executeSupplier(() -> http.get()
                    .uri("/notifications?taskId={id}", taskId)
                    .retrieve()
                    .body(new ParameterizedTypeReference<List<Notification>>() { }));
            return new Result("live", body);
        } catch (CallNotPermittedException e) {
            return new Result("fallback: devre açık, istek hiç gönderilmedi", List.of());
        } catch (RestClientException e) {
            return new Result("fallback: çağrı başarısız", List.of());
        }
    }
}

package com.srehub.notify;

import java.time.Duration;

import com.srehub.config.SreHubProperties;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Hazirlanmis mesajlari n8n webhook'una iletir. n8n kisa sureli erisilemezse artan beklemeyle tekrar dener.
 * Cagiran thread'de calisir (NotificationBatcher ve rapor zamanlayicisi kendi thread'lerinde cagirir).
 */
@Component
public class N8nNotifier {

    static final String TOKEN_HEADER = "X-Webhook-Token";
    static final int MAX_ATTEMPTS = 4;

    private static final Logger log = LoggerFactory.getLogger(N8nNotifier.class);

    private final SreHubProperties.N8n config;
    private final RestClient client;
    private final Duration retryDelay;

    @Autowired
    public N8nNotifier(SreHubProperties properties) {
        this(properties, Duration.ofSeconds(2));
    }

    N8nNotifier(SreHubProperties properties, Duration retryDelay) {
        this.retryDelay = retryDelay;
        this.config = properties.n8n();
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(config.timeout());
        requestFactory.setReadTimeout(config.timeout());
        this.client = RestClient.builder().requestFactory(requestFactory).build();
    }

    public boolean isEnabled() {
        return StringUtils.hasText(config.webhookUrl());
    }

    /** @return mesaj n8n'e ulastiysa true */
    public boolean deliver(Notification notification) {
        if (!isEnabled()) {
            log.debug("n8n webhook URL tanimli degil, '{}' bildirimi atlandi", notification.title());
            return false;
        }
        for (int attempt = 1; ; attempt++) {
            try {
                send(notification);
                log.info("n8n'e {} gonderildi: {}", notification.eventType(), notification.title());
                return true;
            } catch (RestClientException e) {
                if (attempt >= MAX_ATTEMPTS) {
                    // TODO: basarisiz bildirimleri tabloya yazip sonra tekrar deneme (outbox pattern)
                    log.warn("n8n bildirimi {} denemede basarisiz ({}): {}", attempt, notification.title(),
                            e.getMessage());
                    return false;
                }
                log.info("n8n bildirimi basarisiz, tekrar denenecek ({}/{}): {}", attempt, MAX_ATTEMPTS,
                        e.getMessage());
                if (!sleep(retryDelay.multipliedBy(attempt))) {
                    return false;
                }
            }
        }
    }

    private void send(Notification notification) {
        client.post()
                .uri(config.webhookUrl())
                .contentType(MediaType.APPLICATION_JSON)
                .headers(h -> {
                    if (StringUtils.hasText(config.webhookToken())) {
                        h.set(TOKEN_HEADER, config.webhookToken());
                    }
                })
                .body(notification)
                .retrieve()
                .toBodilessEntity();
    }

    private static boolean sleep(Duration duration) {
        try {
            Thread.sleep(duration.toMillis());
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}

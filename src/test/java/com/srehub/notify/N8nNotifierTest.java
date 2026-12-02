package com.srehub.notify;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import com.srehub.config.SreHubProperties;
import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class N8nNotifierTest {

    private HttpServer server;
    private final AtomicInteger calls = new AtomicInteger();
    private volatile int failuresBeforeSuccess;
    private volatile String receivedToken;
    private volatile String receivedBody;

    @BeforeEach
    void startServer() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/webhook/sre-hub", exchange -> {
            int call = calls.incrementAndGet();
            receivedToken = exchange.getRequestHeaders().getFirst(N8nNotifier.TOKEN_HEADER);
            receivedBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            int status = call <= failuresBeforeSuccess ? 404 : 200;
            exchange.sendResponseHeaders(status, -1);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void retriesUntilN8nIsReady() {
        failuresBeforeSuccess = 2;

        assertThat(notifier().deliver(notification())).isTrue();

        assertThat(calls).hasValue(3);
        assertThat(receivedToken).isEqualTo("secret");
        assertThat(receivedBody).contains("\"title\":\"Test başlık\"", "\"eventType\":\"INCIDENT_OPENED\"");
    }

    @Test
    void givesUpAfterMaxAttempts() {
        failuresBeforeSuccess = Integer.MAX_VALUE;

        assertThat(notifier().deliver(notification())).isFalse();

        assertThat(calls).hasValue(N8nNotifier.MAX_ATTEMPTS);
    }

    private N8nNotifier notifier() {
        String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/webhook/sre-hub";
        var props = new SreHubProperties("api", null,
                new SreHubProperties.N8n(url, "secret", Duration.ofSeconds(2)), null, null);
        return new N8nNotifier(props, Duration.ofMillis(10));
    }

    private static Notification notification() {
        return new Notification("INCIDENT_OPENED", Instant.now(), "Test başlık", "metin", "ns", List.of(),
                null, null);
    }
}

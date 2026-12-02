package com.srehub.notify;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import com.srehub.ack.AckLinkSigner;
import com.srehub.config.SreHubProperties;
import com.srehub.incident.IncidentEvent;
import com.srehub.incident.IncidentEvent.Type;
import com.srehub.incident.IncidentResponse;
import com.srehub.incident.IncidentStatus;

import org.junit.jupiter.api.Test;

class NotificationBatcherTest {

    private static final Instant T0 = Instant.parse("2026-12-02T10:00:00Z");

    private final List<Notification> sent = new ArrayList<>();
    private final MutableClock clock = new MutableClock(T0);

    private final N8nNotifier notifier = new N8nNotifier(new SreHubProperties("api", null,
            new SreHubProperties.N8n("http://unused", null, Duration.ofSeconds(1)), null, null)) {
        @Override
        public boolean deliver(Notification notification) {
            sent.add(notification);
            return true;
        }
    };

    private final MessageFormatter formatter =
            new MessageFormatter(new AckLinkSigner(signerProps()), "https://hub.example", clock);

    private final NotificationBatcher batcher =
            new NotificationBatcher(notifier, formatter, Duration.ofSeconds(20), clock);

    @Test
    void groupsEventsOfTheSameNamespaceIntoOneMessage() {
        for (long id = 1; id <= 6; id++) {
            batcher.onIncidentEvent(opened(id, "shop", id % 2 == 0 ? "critical" : "warning"));
        }
        batcher.onIncidentEvent(opened(7, "billing", "warning"));

        batcher.flushIfDue();
        assertThat(sent).as("pencere dolmadan gonderilmez").isEmpty();

        clock.advance(Duration.ofSeconds(21));
        batcher.flushIfDue();

        assertThat(sent).hasSize(2);
        Notification shop = sent.get(0);
        assertThat(shop.title()).isEqualTo("🔴 6 yeni olay - shop");
        assertThat(shop.incidents()).extracting(IncidentResponse::id)
                .as("once critical olaylar").startsWith(2L, 4L, 6L);
        assertThat(shop.text()).contains("Üstlen: https://hub.example/ack/", "Hepsini üstlen: ",
                "Panel: https://hub.example/");
        assertThat(shop.ackAllUrl()).startsWith("https://hub.example/ack/");

        assertThat(sent.get(1).title()).isEqualTo("🟠 Yeni olay #7: AlarmX - svc-7");
        assertThat(sent.get(1).ackAllUrl()).isNull();
    }

    @Test
    void separatesEventTypesAndAcknowledgers() {
        batcher.onIncidentEvent(opened(1, "shop", "warning"));
        batcher.onIncidentEvent(acknowledged(1, "ayse"));
        batcher.onIncidentEvent(acknowledged(2, "ayse"));
        batcher.onIncidentEvent(acknowledged(3, "mehmet"));
        clock.advance(Duration.ofSeconds(30));
        batcher.flushIfDue();

        assertThat(sent).extracting(Notification::title).containsExactly(
                "🟠 Yeni olay #1: AlarmX - svc-1",
                "🟡 ayse 2 olayı üstlendi - shop",
                "🟡 #3 üstlenildi: mehmet - AlarmX");
    }

    @Test
    void longBatchesAreTruncated() {
        for (long id = 1; id <= MessageFormatter.MAX_LINES + 5; id++) {
            batcher.onIncidentEvent(opened(id, "shop", "warning"));
        }
        clock.advance(Duration.ofSeconds(30));
        batcher.flushIfDue();

        assertThat(sent.get(0).text()).contains("… ve 5 olay daha (panelde)");
        assertThat(sent.get(0).incidents()).hasSize(MessageFormatter.MAX_LINES + 5);
    }

    private static IncidentEvent opened(long id, String namespace, String severity) {
        return new IncidentEvent(Type.INCIDENT_OPENED, T0, incident(id, namespace, severity, IncidentStatus.OPEN,
                null));
    }

    private static IncidentEvent acknowledged(long id, String by) {
        return new IncidentEvent(Type.INCIDENT_ACKNOWLEDGED, T0,
                incident(id, "shop", "warning", IncidentStatus.ACKNOWLEDGED, by));
    }

    private static IncidentResponse incident(long id, String namespace, String severity, IncidentStatus status,
                                             String ackBy) {
        return new IncidentResponse(id, "fp-" + id, "AlarmX", severity, namespace, "svc-" + id, "Özet " + id,
                null, null, status, T0, T0, ackBy == null ? null : T0.plusSeconds(120), ackBy, null, null);
    }

    private static SreHubProperties signerProps() {
        return new SreHubProperties("api-token", null, null, null, null);
    }

    static final class MutableClock extends Clock {
        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration d) {
            now = now.plus(d);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public java.time.ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }
    }
}

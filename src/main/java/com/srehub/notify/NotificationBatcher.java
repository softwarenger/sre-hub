package com.srehub.notify;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import jakarta.annotation.PreDestroy;

import com.srehub.config.SreHubProperties;
import com.srehub.incident.IncidentEvent;
import com.srehub.incident.IncidentResponse;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Olay bildirimlerini kisa bir pencerede toplar ve gruplayarak gonderir.
 *
 * Ilk olay geldiginde pencere baslar; pencere dolunca biriken olaylar (olay tipi + namespace, ustlenmede
 * ayrica ustlenen kisi) bazinda gruplanir ve her grup icin TEK mesaj gider. Ornek: ayni anda 6 alarm
 * acilirsa Zoom'a 6 degil 1 mesaj duser.
 *
 * Bekleyen bildirimler bellekte tutulur; uygulama kapanirken gonderilir, beklenmedik cokmede kaybolabilir.
 */
@Component
public class NotificationBatcher {

    private final N8nNotifier notifier;
    private final MessageFormatter formatter;
    private final Duration window;
    private final Clock clock;

    private final List<IncidentEvent> pending = new ArrayList<>();
    private Instant windowStartedAt;

    @Autowired
    public NotificationBatcher(N8nNotifier notifier, MessageFormatter formatter, SreHubProperties properties) {
        this(notifier, formatter, properties.batchWindow(), Clock.systemUTC());
    }

    NotificationBatcher(N8nNotifier notifier, MessageFormatter formatter, Duration window, Clock clock) {
        this.notifier = notifier;
        this.formatter = formatter;
        this.window = window;
        this.clock = clock;
    }

    /** Olay veritabanina kaydedildikten sonra cagrilir. */
    @TransactionalEventListener(fallbackExecution = true)
    public void onIncidentEvent(IncidentEvent event) {
        synchronized (this) {
            if (pending.isEmpty()) {
                windowStartedAt = clock.instant();
            }
            pending.add(event);
        }
        if (window.isZero()) {
            flushIfDue();
        }
    }

    @Scheduled(fixedDelay = 2000)
    public void flushIfDue() {
        List<IncidentEvent> batch;
        synchronized (this) {
            if (pending.isEmpty() || clock.instant().isBefore(windowStartedAt.plus(window))) {
                return;
            }
            batch = new ArrayList<>(pending);
            pending.clear();
        }
        send(batch);
    }

    @PreDestroy
    public void flushAll() {
        List<IncidentEvent> batch;
        synchronized (this) {
            batch = new ArrayList<>(pending);
            pending.clear();
        }
        send(batch);
    }

    private void send(List<IncidentEvent> batch) {
        if (batch.isEmpty()) {
            return;
        }
        for (Group group : group(batch).values()) {
            notifier.deliver(formatter.incidents(group.type(), group.namespace(), group.incidents()));
        }
    }

    /** Gelis sirasini koruyarak gruplar; ayni olay bir grupta yalnizca bir kez yer alir (son hali). */
    static Map<String, Group> group(List<IncidentEvent> events) {
        Map<String, Group> groups = new LinkedHashMap<>();
        for (IncidentEvent event : events) {
            IncidentResponse incident = event.incident();
            String actor = event.eventType() == IncidentEvent.Type.INCIDENT_ACKNOWLEDGED
                    ? incident.acknowledgedBy() : "";
            String key = event.eventType() + "|" + Objects.toString(incident.namespace(), "") + "|" + actor;
            Group group = groups.computeIfAbsent(key,
                    k -> new Group(event.eventType(), incident.namespace(), new ArrayList<>()));
            group.incidents().removeIf(i -> Objects.equals(i.id(), incident.id()));
            group.incidents().add(incident);
        }
        return groups;
    }

    record Group(IncidentEvent.Type type, String namespace, List<IncidentResponse> incidents) {
    }
}

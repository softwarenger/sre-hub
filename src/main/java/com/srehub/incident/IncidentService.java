package com.srehub.incident;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalDouble;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.srehub.alert.AlertmanagerWebhook;
import com.srehub.alert.AlertmanagerWebhook.Alert;
import com.srehub.config.SreHubProperties;
import com.srehub.incident.IncidentEvent.Type;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class IncidentService {

    private static final Logger log = LoggerFactory.getLogger(IncidentService.class);

    /** Servis adini bulmak icin sirayla bakilan label'lar (OpenShift/Prometheus konvansiyonlari). */
    private static final List<String> SERVICE_LABELS = List.of("service", "app", "deployment", "job", "pod");

    private final IncidentRepository repository;
    private final ApplicationEventPublisher events;
    private final Clock clock;
    private final ZoneId zone;

    @Autowired
    public IncidentService(IncidentRepository repository, ApplicationEventPublisher events,
                           SreHubProperties properties) {
        this(repository, events, Clock.systemUTC(), properties.zone());
    }

    IncidentService(IncidentRepository repository, ApplicationEventPublisher events, Clock clock, ZoneId zone) {
        this.repository = repository;
        this.events = events;
        this.clock = clock;
        this.zone = zone;
    }

    public record IngestResult(int opened, int updated, int resolved, int ignored) {
    }

    /**
     * Alertmanager payload'ini isler:
     * firing + acik olay yok  -> yeni olay acilir, n8n'e INCIDENT_OPENED gider
     * firing + acik olay var  -> sadece lastSeenAt guncellenir (tekrar bildirim yok)
     * resolved + acik olay var -> olay kapanir, n8n'e INCIDENT_RESOLVED gider
     */
    @Transactional
    public IngestResult ingest(AlertmanagerWebhook payload) {
        int opened = 0, updated = 0, resolved = 0, ignored = 0;
        Instant now = clock.instant();

        for (Alert alert : Objects.requireNonNullElse(payload.alerts(), List.<Alert>of())) {
            if (alert.fingerprint() == null || alert.fingerprint().isBlank()) {
                ignored++;
                continue;
            }
            var active = repository.findFirstByFingerprintAndStatusNotOrderByStartedAtDesc(
                    alert.fingerprint(), IncidentStatus.RESOLVED);

            if (alert.isFiring()) {
                if (active.isPresent()) {
                    active.get().touch(now);
                    updated++;
                } else {
                    Incident incident = repository.save(toIncident(alert, now));
                    // Alertmanager saati ileride ise baslangic zamanini simdiye cek
                    incident.clampStartedAt(now);
                    publish(Type.INCIDENT_OPENED, incident, now);
                    log.info("Yeni olay #{} acildi: {} ({})", incident.getId(), incident.getAlertName(),
                            incident.getService());
                    opened++;
                }
            } else if (alert.isResolved() && active.isPresent()) {
                Incident incident = active.get();
                Instant endsAt = alert.endsAt() != null && alert.endsAt().isAfter(incident.getStartedAt())
                        ? alert.endsAt() : now;
                incident.resolve("alertmanager", endsAt);
                publish(Type.INCIDENT_RESOLVED, incident, now);
                log.info("Olay #{} cozuldu", incident.getId());
                resolved++;
            } else {
                ignored++;
            }
        }
        return new IngestResult(opened, updated, resolved, ignored);
    }

    @Transactional(readOnly = true)
    public List<IncidentResponse> list(IncidentStatus status) {
        List<Incident> incidents = status == null
                ? repository.findTop100ByOrderByStartedAtDesc()
                : repository.findTop100ByStatusOrderByStartedAtDesc(status);
        return incidents.stream().map(IncidentResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public IncidentResponse get(long id) {
        return IncidentResponse.from(find(id));
    }

    @Transactional
    public IncidentResponse acknowledge(long id, String by) {
        Incident incident = find(id);
        Instant now = clock.instant();
        try {
            if (incident.acknowledge(by, now)) {
                publish(Type.INCIDENT_ACKNOWLEDGED, incident, now);
            }
        } catch (IllegalStateException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, e.getMessage());
        }
        return IncidentResponse.from(incident);
    }

    @Transactional
    public IncidentResponse resolve(long id, String by) {
        Incident incident = find(id);
        Instant now = clock.instant();
        if (incident.resolve(by, now)) {
            publish(Type.INCIDENT_RESOLVED, incident, now);
        }
        return IncidentResponse.from(incident);
    }

    @Transactional(readOnly = true)
    public IncidentStats stats(int windowDays) {
        Instant now = clock.instant();
        Instant since = now.minus(Duration.ofDays(windowDays));
        List<Incident> window = repository.findByStartedAtAfter(since);

        Map<String, Long> bySeverity = window.stream().collect(Collectors.groupingBy(
                i -> Objects.requireNonNullElse(i.getSeverity(), "none"), TreeMap::new, Collectors.counting()));

        List<IncidentStats.ServiceCount> topServices = window.stream()
                .collect(Collectors.groupingBy(
                        i -> Objects.toString(i.getNamespace(), "-") + "\u0000" + Objects.toString(i.getService(), "-"),
                        Collectors.counting()))
                .entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed().thenComparing(Map.Entry::getKey))
                .limit(10)
                .map(e -> {
                    String[] key = e.getKey().split("\u0000", 2);
                    return new IncidentStats.ServiceCount(key[0], key[1], e.getValue());
                })
                .toList();

        Map<LocalDate, Long> counts = window.stream().collect(Collectors.groupingBy(
                i -> LocalDate.ofInstant(i.getStartedAt(), zone), Collectors.counting()));
        LocalDate today = LocalDate.ofInstant(now, zone);
        List<IncidentStats.DayCount> perDay = Stream.iterate(today.minusDays(windowDays - 1L), d -> d.plusDays(1))
                .limit(windowDays)
                .map(d -> new IncidentStats.DayCount(d, counts.getOrDefault(d, 0L)))
                .toList();

        return new IncidentStats(
                windowDays,
                repository.countByStatus(IncidentStatus.OPEN),
                repository.countByStatus(IncidentStatus.ACKNOWLEDGED),
                window.size(),
                window.stream().filter(i -> i.getStatus() == IncidentStatus.RESOLVED).count(),
                averageMinutes(window, Incident::getAcknowledgedAt),
                averageMinutes(window, Incident::getResolvedAt),
                bySeverity,
                topServices,
                perDay);
    }

    private static Double averageMinutes(List<Incident> incidents, Function<Incident, Instant> end) {
        OptionalDouble avg = incidents.stream()
                .filter(i -> end.apply(i) != null)
                // Sunucular arasi saat farki negatif sure uretmesin
                .mapToLong(i -> Math.max(0, Duration.between(i.getStartedAt(), end.apply(i)).toSeconds()))
                .average();
        return avg.isPresent() ? Math.round(avg.getAsDouble() / 60.0 * 10) / 10.0 : null;
    }

    private Incident find(long id) {
        return repository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Olay bulunamadi: " + id));
    }

    private void publish(Type type, Incident incident, Instant now) {
        events.publishEvent(new IncidentEvent(type, now, IncidentResponse.from(incident)));
    }

    private static Incident toIncident(Alert alert, Instant now) {
        String service = SERVICE_LABELS.stream().map(alert::label).filter(Objects::nonNull).findFirst()
                .orElse(null);
        String summary = Objects.requireNonNullElse(alert.annotation("summary"), alert.annotation("message"));
        String alertName = Objects.requireNonNullElse(alert.label("alertname"), "unknown");
        return new Incident(alert.fingerprint(), alertName, alert.label("severity"), alert.label("namespace"),
                service, summary, alert.annotation("description"), alert.generatorURL(), alert.startsAt(), now);
    }
}

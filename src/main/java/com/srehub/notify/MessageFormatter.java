package com.srehub.notify;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

import com.srehub.ack.AckLinkSigner;
import com.srehub.config.SreHubProperties;
import com.srehub.incident.IncidentEvent;
import com.srehub.incident.IncidentResponse;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Olay bildirimlerinin baslik ve metnini hazirlar (Zoom ve e-postada ayni metin kullanilir).
 * Mesajlarin dili/bicimi buradan degistirilir; n8n sadece iletir.
 */
@Component
public class MessageFormatter {

    /** Mesaj cok uzamasin; fazlasi icin panele yonlendirilir. */
    static final int MAX_LINES = 15;

    private final AckLinkSigner signer;
    private final String baseUrl;
    private final Clock clock;

    @Autowired
    public MessageFormatter(AckLinkSigner signer, SreHubProperties properties) {
        this(signer, properties.publicBaseUrl(), Clock.systemUTC());
    }

    MessageFormatter(AckLinkSigner signer, String baseUrl, Clock clock) {
        this.signer = signer;
        this.baseUrl = baseUrl;
        this.clock = clock;
    }

    public String dashboardUrl() {
        return baseUrl == null ? null : baseUrl + "/";
    }

    public Notification incidents(IncidentEvent.Type type, String namespace, List<IncidentResponse> incidents) {
        return switch (type) {
            case INCIDENT_OPENED -> opened(namespace, incidents);
            case INCIDENT_ACKNOWLEDGED -> acknowledged(namespace, incidents);
            case INCIDENT_RESOLVED -> resolved(namespace, incidents);
        };
    }

    private Notification opened(String namespace, List<IncidentResponse> incidents) {
        // Once en kritik olaylar
        List<IncidentResponse> sorted = incidents.stream()
                .sorted(Comparator.comparingInt((IncidentResponse i) -> severityRank(i.severity()))
                        .thenComparing(IncidentResponse::id))
                .toList();
        IncidentResponse first = sorted.get(0);
        String icon = severityIcon(first.severity());
        String title = sorted.size() == 1
                ? "%s Yeni olay #%d: %s - %s".formatted(icon, first.id(), first.alertName(), orDash(first.service()))
                : "%s %d yeni olay - %s".formatted(icon, sorted.size(), orDash(namespace));

        StringBuilder text = new StringBuilder();
        text.append("Namespace: ").append(orDash(namespace)).append('\n');
        appendLines(text, sorted, i -> {
            StringBuilder line = new StringBuilder()
                    .append("• #").append(i.id()).append(" [").append(orDash(i.severity())).append("] ")
                    .append(i.alertName()).append(" - ").append(orDash(i.service()));
            if (i.summary() != null) {
                line.append("\n   ").append(i.summary());
            }
            String ack = ackUrl(List.of(i.id()));
            if (ack != null) {
                line.append("\n   Üstlen: ").append(ack);
            }
            return line.toString();
        });

        String ackAll = sorted.size() > 1 ? ackUrl(sorted.stream().map(IncidentResponse::id).toList()) : null;
        if (ackAll != null) {
            text.append("\nHepsini üstlen: ").append(ackAll);
        }
        return build(IncidentEvent.Type.INCIDENT_OPENED, title, text, namespace, sorted, ackAll);
    }

    private Notification acknowledged(String namespace, List<IncidentResponse> incidents) {
        IncidentResponse first = incidents.get(0);
        String by = orDash(first.acknowledgedBy());
        String title = incidents.size() == 1
                ? "🟡 #%d üstlenildi: %s - %s".formatted(first.id(), by, first.alertName())
                : "🟡 %s %d olayı üstlendi - %s".formatted(by, incidents.size(), orDash(namespace));

        StringBuilder text = new StringBuilder();
        text.append("Üstlenen: ").append(by).append('\n');
        appendLines(text, incidents, i -> "• #%d %s - %s (alarmdan %s sonra)".formatted(i.id(), i.alertName(),
                orDash(i.service()), minutes(i.startedAt(), i.acknowledgedAt())));
        return build(IncidentEvent.Type.INCIDENT_ACKNOWLEDGED, title, text, namespace, incidents, null);
    }

    private Notification resolved(String namespace, List<IncidentResponse> incidents) {
        IncidentResponse first = incidents.get(0);
        String title = incidents.size() == 1
                ? "✅ #%d çözüldü: %s - %s (%s)".formatted(first.id(), first.alertName(), orDash(first.service()),
                        minutes(first.startedAt(), first.resolvedAt()))
                : "✅ %d olay çözüldü - %s".formatted(incidents.size(), orDash(namespace));

        StringBuilder text = new StringBuilder();
        text.append("Namespace: ").append(orDash(namespace)).append('\n');
        appendLines(text, incidents, i -> "• #%d %s - %s | süre %s | kapatan: %s".formatted(i.id(), i.alertName(),
                orDash(i.service()), minutes(i.startedAt(), i.resolvedAt()), orDash(i.resolvedBy())));
        return build(IncidentEvent.Type.INCIDENT_RESOLVED, title, text, namespace, incidents, null);
    }

    private Notification build(IncidentEvent.Type type, String title, StringBuilder text, String namespace,
                               List<IncidentResponse> incidents, String ackAll) {
        String dashboard = dashboardUrl();
        if (dashboard != null) {
            text.append("\nPanel: ").append(dashboard);
        }
        return new Notification(type.name(), clock.instant(), title, text.toString().strip(), namespace,
                incidents, ackAll, dashboard);
    }

    private static void appendLines(StringBuilder text, List<IncidentResponse> incidents,
                                    java.util.function.Function<IncidentResponse, String> line) {
        incidents.stream().limit(MAX_LINES).forEach(i -> text.append(line.apply(i)).append('\n'));
        if (incidents.size() > MAX_LINES) {
            text.append("… ve ").append(incidents.size() - MAX_LINES).append(" olay daha (panelde)\n");
        }
    }

    private String ackUrl(List<Long> ids) {
        return baseUrl == null ? null : baseUrl + "/ack/" + signer.sign(ids);
    }

    static String minutes(Instant from, Instant to) {
        if (from == null || to == null) {
            return "-";
        }
        long min = Math.max(0, Duration.between(from, to).toMinutes());
        return min < 60 ? min + " dk" : "%d sa %d dk".formatted(min / 60, min % 60);
    }

    static int severityRank(String severity) {
        return switch (Objects.toString(severity, "").toLowerCase()) {
            case "critical" -> 0;
            case "warning" -> 1;
            default -> 2;
        };
    }

    static String severityIcon(String severity) {
        return switch (severityRank(severity)) {
            case 0 -> "🔴";
            case 1 -> "🟠";
            default -> "🔵";
        };
    }

    private static String orDash(String value) {
        return value == null || value.isBlank() ? "-" : value;
    }
}

package com.srehub.report;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.srehub.config.SreHubProperties;
import com.srehub.incident.IncidentResponse;
import com.srehub.incident.IncidentService;
import com.srehub.incident.IncidentStats;
import com.srehub.incident.IncidentStatus;
import com.srehub.notify.MessageFormatter;
import com.srehub.notify.N8nNotifier;
import com.srehub.notify.Notification;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Gunluk SRE raporu: son N gunun olay sayilari, MTTA/MTTR, en sorunlu servisler ve hala acik olaylar.
 * Her gun {@code sre-hub.report.cron} zamaninda n8n uzerinden Zoom'a ve e-postaya gider.
 */
@Service
public class DailyReportService {

    public static final String EVENT_TYPE = "DAILY_REPORT";

    private static final Logger log = LoggerFactory.getLogger(DailyReportService.class);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.forLanguageTag("tr"));
    private static final int MAX_OPEN_LINES = 10;

    private final IncidentService incidents;
    private final N8nNotifier notifier;
    private final MessageFormatter formatter;
    private final ZoneId zone;
    private final Clock clock;

    @Autowired
    public DailyReportService(IncidentService incidents, N8nNotifier notifier, MessageFormatter formatter,
                              SreHubProperties properties) {
        this(incidents, notifier, formatter, properties.zone(), Clock.systemUTC());
    }

    DailyReportService(IncidentService incidents, N8nNotifier notifier, MessageFormatter formatter, ZoneId zone,
                       Clock clock) {
        this.incidents = incidents;
        this.notifier = notifier;
        this.formatter = formatter;
        this.zone = zone;
        this.clock = clock;
    }

    @Scheduled(cron = "${sre-hub.report.cron:0 0 9 * * *}", zone = "${sre-hub.report.zone:Europe/Istanbul}")
    public void sendScheduled() {
        log.info("Gunluk rapor hazirlaniyor");
        notifier.deliver(build(1));
    }

    /** @return gonderilen (veya n8n kapaliysa gonderilecek olan) rapor */
    public Notification send(int days) {
        Notification report = build(days);
        notifier.deliver(report);
        return report;
    }

    public Notification build(int days) {
        IncidentStats stats = incidents.stats(days);
        Instant now = clock.instant();
        List<IncidentResponse> active = new ArrayList<>(incidents.list(IncidentStatus.OPEN));
        active.addAll(incidents.list(IncidentStatus.ACKNOWLEDGED));
        active.sort(Comparator.comparing(IncidentResponse::startedAt));

        String period = days == 1 ? "son 24 saat" : "son " + days + " gün";
        String title = "📊 %s SRE raporu (%s) - %s".formatted(days == 1 ? "Günlük" : "Dönemsel", period,
                DATE.format(LocalDate.ofInstant(now, zone)));

        StringBuilder text = new StringBuilder();
        if (stats.totalInWindow() == 0) {
            text.append("Bu dönemde yeni olay yok 🎉\n");
        } else {
            text.append("Yeni olay: ").append(stats.totalInWindow()).append(severityBreakdown(stats.bySeverity()))
                    .append(" | çözülen: ").append(stats.resolvedInWindow()).append('\n');
            text.append("MTTA (ort. üstlenme): ").append(minutes(stats.mttaMinutes()))
                    .append(" | MTTR (ort. çözüm): ").append(minutes(stats.mttrMinutes())).append('\n');
            text.append("\nEn çok alarm üreten servisler:\n");
            int rank = 1;
            for (IncidentStats.ServiceCount s : stats.topServices().stream().limit(5).toList()) {
                text.append("  ").append(rank++).append(". ").append(s.namespace()).append('/').append(s.service())
                        .append(" - ").append(s.count()).append(" olay\n");
            }
        }

        text.append("\nŞu an aktif: ").append(stats.openNow() + stats.acknowledgedNow())
                .append(" (üstlenilmemiş ").append(stats.openNow())
                .append(", üstlenilmiş ").append(stats.acknowledgedNow()).append(")\n");
        active.stream().limit(MAX_OPEN_LINES).forEach(i -> text.append("  • #").append(i.id()).append(' ')
                .append(i.alertName()).append(" - ").append(i.namespace()).append('/').append(i.service())
                .append(" | ").append(age(i.startedAt(), now)).append(" önce açıldı")
                .append(i.status() == IncidentStatus.OPEN ? " | ÜSTLENİLMEDİ" : " | " + i.acknowledgedBy())
                .append('\n'));
        if (active.size() > MAX_OPEN_LINES) {
            text.append("  … ve ").append(active.size() - MAX_OPEN_LINES).append(" olay daha\n");
        }

        String dashboard = formatter.dashboardUrl();
        if (dashboard != null) {
            text.append("\nPanel: ").append(dashboard);
        }
        return new Notification(EVENT_TYPE, now, title, text.toString().strip(), null, active, null, dashboard);
    }

    private static String severityBreakdown(Map<String, Long> bySeverity) {
        if (bySeverity.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder(" (");
        bySeverity.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .forEach(e -> sb.append(sb.length() > 2 ? ", " : "").append(e.getKey()).append(' ').append(e.getValue()));
        return sb.append(')').toString();
    }

    private static String minutes(Double value) {
        return value == null ? "-" : value + " dk";
    }

    private static String age(Instant from, Instant now) {
        long min = Math.max(0, Duration.between(from, now).toMinutes());
        if (min < 60) {
            return min + " dk";
        }
        if (min < 1440) {
            return "%d sa %d dk".formatted(min / 60, min % 60);
        }
        return "%d gün %d sa".formatted(min / 1440, min % 1440 / 60);
    }
}

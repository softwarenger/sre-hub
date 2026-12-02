package com.srehub.incident;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

@Entity
@Table(name = "incident")
public class Incident {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Alertmanager'in alarm icin urettigi sabit kimlik (ayni label seti = ayni fingerprint) */
    @Column(nullable = false, length = 128)
    private String fingerprint;

    @Column(name = "alert_name", nullable = false)
    private String alertName;

    @Column(length = 32)
    private String severity;

    private String namespace;

    private String service;

    @Column(length = 1000)
    private String summary;

    @Column(length = 4000)
    private String description;

    @Column(name = "generator_url", length = 2000)
    private String generatorUrl;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private IncidentStatus status;

    @Column(name = "started_at", nullable = false)
    private Instant startedAt;

    @Column(name = "last_seen_at", nullable = false)
    private Instant lastSeenAt;

    @Column(name = "acknowledged_at")
    private Instant acknowledgedAt;

    @Column(name = "acknowledged_by")
    private String acknowledgedBy;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    @Column(name = "resolved_by")
    private String resolvedBy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Version
    private long version;

    protected Incident() {
        // JPA icin
    }

    public Incident(String fingerprint, String alertName, String severity, String namespace, String service,
                    String summary, String description, String generatorUrl, Instant startedAt, Instant now) {
        this.fingerprint = fingerprint;
        this.alertName = truncate(alertName, 255);
        this.severity = truncate(severity, 32);
        this.namespace = truncate(namespace, 255);
        this.service = truncate(service, 255);
        this.summary = truncate(summary, 1000);
        this.description = truncate(description, 4000);
        this.generatorUrl = truncate(generatorUrl, 2000);
        this.status = IncidentStatus.OPEN;
        this.startedAt = startedAt != null ? startedAt : now;
        this.lastSeenAt = now;
        this.createdAt = now;
    }

    /** Gelecekte bir baslangic zamani (saat farki) varsa simdiye ceker. */
    public void clampStartedAt(Instant now) {
        if (startedAt.isAfter(now)) {
            this.startedAt = now;
        }
    }

    /** Ayni alarm tekrar "firing" geldi: sadece son gorulme zamanini guncelle. */
    public void touch(Instant now) {
        this.lastSeenAt = now;
    }

    /** @return durum gercekten degistiyse true (tekrar ack idempotent) */
    public boolean acknowledge(String by, Instant now) {
        if (status == IncidentStatus.RESOLVED) {
            throw new IllegalStateException("Cozulmus olay ustlenilemez");
        }
        if (status == IncidentStatus.ACKNOWLEDGED) {
            return false;
        }
        this.status = IncidentStatus.ACKNOWLEDGED;
        this.acknowledgedAt = now;
        this.acknowledgedBy = truncate(by, 255);
        return true;
    }

    /** @return durum gercekten degistiyse true */
    public boolean resolve(String by, Instant at) {
        if (status == IncidentStatus.RESOLVED) {
            return false;
        }
        this.status = IncidentStatus.RESOLVED;
        this.resolvedAt = at;
        this.resolvedBy = truncate(by, 255);
        return true;
    }

    private static String truncate(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }

    public Long getId() { return id; }
    public String getFingerprint() { return fingerprint; }
    public String getAlertName() { return alertName; }
    public String getSeverity() { return severity; }
    public String getNamespace() { return namespace; }
    public String getService() { return service; }
    public String getSummary() { return summary; }
    public String getDescription() { return description; }
    public String getGeneratorUrl() { return generatorUrl; }
    public IncidentStatus getStatus() { return status; }
    public Instant getStartedAt() { return startedAt; }
    public Instant getLastSeenAt() { return lastSeenAt; }
    public Instant getAcknowledgedAt() { return acknowledgedAt; }
    public String getAcknowledgedBy() { return acknowledgedBy; }
    public Instant getResolvedAt() { return resolvedAt; }
    public String getResolvedBy() { return resolvedBy; }
    public Instant getCreatedAt() { return createdAt; }
}

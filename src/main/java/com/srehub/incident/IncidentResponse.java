package com.srehub.incident;

import java.time.Instant;

/** API ve n8n'e gonderilen olay gorunumu. */
public record IncidentResponse(
        Long id,
        String fingerprint,
        String alertName,
        String severity,
        String namespace,
        String service,
        String summary,
        String description,
        String generatorUrl,
        IncidentStatus status,
        Instant startedAt,
        Instant lastSeenAt,
        Instant acknowledgedAt,
        String acknowledgedBy,
        Instant resolvedAt,
        String resolvedBy) {

    public static IncidentResponse from(Incident i) {
        return new IncidentResponse(i.getId(), i.getFingerprint(), i.getAlertName(), i.getSeverity(),
                i.getNamespace(), i.getService(), i.getSummary(), i.getDescription(), i.getGeneratorUrl(),
                i.getStatus(), i.getStartedAt(), i.getLastSeenAt(), i.getAcknowledgedAt(), i.getAcknowledgedBy(),
                i.getResolvedAt(), i.getResolvedBy());
    }
}

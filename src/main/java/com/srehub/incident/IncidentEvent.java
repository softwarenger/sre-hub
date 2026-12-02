package com.srehub.incident;

import java.time.Instant;

/** Olay durumu degistiginde yayinlanir; N8nNotifier bunu n8n'e iletir. */
public record IncidentEvent(Type eventType, Instant occurredAt, IncidentResponse incident) {

    public enum Type {
        INCIDENT_OPENED,
        INCIDENT_ACKNOWLEDGED,
        INCIDENT_RESOLVED
    }
}

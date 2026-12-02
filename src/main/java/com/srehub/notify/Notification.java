package com.srehub.notify;

import java.time.Instant;
import java.util.List;

import com.srehub.incident.IncidentResponse;

/**
 * n8n'e gonderilen mesaj. n8n workflow'u sadece {@code title} ve {@code text}'i Zoom'a ve e-postaya iletir;
 * diger alanlar yeni kanallar veya ozel bicimlendirme icin hazir veridir.
 *
 * @param eventType  INCIDENT_OPENED, INCIDENT_ACKNOWLEDGED, INCIDENT_RESOLVED veya DAILY_REPORT
 * @param namespace  Gruplanan olaylarin namespace'i (rapor icin null)
 * @param incidents  Mesajdaki olaylar (rapor icin acik olaylar)
 * @param ackAllUrl  Birden fazla yeni olay varsa hepsini tek seferde ustlenme baglantisi
 */
public record Notification(
        String eventType,
        Instant occurredAt,
        String title,
        String text,
        String namespace,
        List<IncidentResponse> incidents,
        String ackAllUrl,
        String dashboardUrl) {
}

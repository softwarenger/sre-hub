package com.srehub.config;

import java.time.Duration;
import java.time.ZoneId;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * application.yml icindeki "sre-hub" ayarlari.
 *
 * @param publicUrl Disaridan erisilen adres (Route). Mesajlardaki "Ustlen" ve "Panel" baglantilari bununla
 *                  olusturulur; bos ise baglanti eklenmez.
 */
@ConfigurationProperties("sre-hub")
public record SreHubProperties(String apiToken, String publicUrl, N8n n8n, Notifications notifications, Report report) {

    public record N8n(String webhookUrl, String webhookToken, Duration timeout) {
    }

    /**
     * @param batchWindow Ilk olaydan sonra bu kadar beklenir; bu surede gelen olaylar tek mesajda toplanir.
     *                    0 ise her olay hemen gonderilir.
     */
    public record Notifications(Duration batchWindow) {
    }

    /**
     * @param cron Gunluk raporun gonderilme zamani (Spring cron, "-" ise kapali)
     * @param zone Rapor ve gunluk istatistikler icin saat dilimi
     */
    public record Report(String cron, ZoneId zone) {
    }

    /** Sonunda "/" olmadan; tanimli degilse null. */
    public String publicBaseUrl() {
        if (publicUrl == null || publicUrl.isBlank()) {
            return null;
        }
        String url = publicUrl.trim();
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    public ZoneId zone() {
        return report != null && report.zone() != null ? report.zone() : ZoneId.of("Europe/Istanbul");
    }

    public Duration batchWindow() {
        return notifications != null && notifications.batchWindow() != null ? notifications.batchWindow() : Duration.ZERO;
    }
}

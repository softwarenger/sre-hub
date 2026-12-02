package com.srehub.alert;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Prometheus Alertmanager webhook govdesi (version "4").
 * Bkz: https://prometheus.io/docs/alerting/latest/configuration/#webhook_config
 * OpenShift'in dahili Alertmanager'i da ayni formati gonderir.
 */
public record AlertmanagerWebhook(
        String version,
        String groupKey,
        String status,
        String receiver,
        Map<String, String> groupLabels,
        Map<String, String> commonLabels,
        Map<String, String> commonAnnotations,
        String externalURL,
        List<Alert> alerts) {

    public record Alert(
            String status,
            Map<String, String> labels,
            Map<String, String> annotations,
            Instant startsAt,
            Instant endsAt,
            String generatorURL,
            String fingerprint) {

        public String label(String key) {
            return labels == null ? null : labels.get(key);
        }

        public String annotation(String key) {
            return annotations == null ? null : annotations.get(key);
        }

        public boolean isFiring() {
            return "firing".equalsIgnoreCase(status);
        }

        public boolean isResolved() {
            return "resolved".equalsIgnoreCase(status);
        }
    }
}

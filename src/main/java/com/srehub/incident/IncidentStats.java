package com.srehub.incident;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * Temel SRE metrikleri (pencere: son {@code windowDays} gun).
 *
 * @param mttaMinutes      Mean Time To Acknowledge - alarmdan ustlenmeye ortalama sure (dk)
 * @param mttrMinutes      Mean Time To Resolve - alarmdan cozume ortalama sure (dk)
 * @param resolvedInWindow Pencerede acilip cozulmus olay sayisi
 * @param bySeverity       Pencerede acilan olaylarin onem derecesine gore dagilimi
 * @param topServices      En cok olay ureten servisler (en fazla 10)
 * @param perDay           Gun gun acilan olay sayisi (bos gunler 0 ile; rapor saat dilimine gore)
 */
public record IncidentStats(
        int windowDays,
        long openNow,
        long acknowledgedNow,
        long totalInWindow,
        long resolvedInWindow,
        Double mttaMinutes,
        Double mttrMinutes,
        Map<String, Long> bySeverity,
        List<ServiceCount> topServices,
        List<DayCount> perDay) {

    public record ServiceCount(String namespace, String service, long count) {
    }

    public record DayCount(LocalDate date, long count) {
    }
}

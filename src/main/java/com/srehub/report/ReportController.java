package com.srehub.report;

import com.srehub.notify.Notification;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/reports")
public class ReportController {

    private final DailyReportService reports;

    public ReportController(DailyReportService reports) {
        this.reports = reports;
    }

    /** Raporu gondermeden onizle. */
    @GetMapping("/daily")
    public Notification preview(@RequestParam(defaultValue = "1") int days) {
        return reports.build(clamp(days));
    }

    /** Raporu hemen n8n'e (Zoom + e-posta) gonder. */
    @PostMapping("/daily")
    public Notification send(@RequestParam(defaultValue = "1") int days) {
        return reports.send(clamp(days));
    }

    private static int clamp(int days) {
        return Math.max(1, Math.min(days, 365));
    }
}

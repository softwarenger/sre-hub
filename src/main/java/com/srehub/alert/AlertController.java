package com.srehub.alert;

import com.srehub.incident.IncidentService;
import com.srehub.incident.IncidentService.IngestResult;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/alerts")
public class AlertController {

    private final IncidentService incidentService;

    public AlertController(IncidentService incidentService) {
        this.incidentService = incidentService;
    }

    /** Alertmanager'in webhook receiver'i bu adrese POST eder. */
    @PostMapping("/alertmanager")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public IngestResult receive(@RequestBody AlertmanagerWebhook payload) {
        return incidentService.ingest(payload);
    }
}

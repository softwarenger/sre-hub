package com.srehub.incident;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class IncidentController {

    private final IncidentService service;

    public IncidentController(IncidentService service) {
        this.service = service;
    }

    public record ActorRequest(@NotBlank String by) {
    }

    @GetMapping("/incidents")
    public List<IncidentResponse> list(@RequestParam(required = false) IncidentStatus status) {
        return service.list(status);
    }

    @GetMapping("/incidents/{id}")
    public IncidentResponse get(@PathVariable long id) {
        return service.get(id);
    }

    @PostMapping("/incidents/{id}/acknowledge")
    public IncidentResponse acknowledge(@PathVariable long id, @Valid @RequestBody ActorRequest request) {
        return service.acknowledge(id, request.by());
    }

    @PostMapping("/incidents/{id}/resolve")
    public IncidentResponse resolve(@PathVariable long id, @Valid @RequestBody ActorRequest request) {
        return service.resolve(id, request.by());
    }

    @GetMapping("/stats")
    public IncidentStats stats(@RequestParam(defaultValue = "30") int days) {
        return service.stats(Math.max(1, Math.min(days, 365)));
    }
}

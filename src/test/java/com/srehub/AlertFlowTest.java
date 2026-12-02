package com.srehub;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.srehub.ack.AckLinkSigner;
import com.srehub.config.ApiTokenFilter;
import com.srehub.incident.IncidentEvent;
import com.srehub.incident.IncidentRepository;
import com.srehub.incident.IncidentStatus;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:srehub;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "sre-hub.api-token=test-token"
})
@RecordApplicationEvents
class AlertFlowTest {

    private static final String AUTH = "Bearer test-token";

    private static final String FIRING = """
            {
              "version": "4", "status": "firing", "receiver": "sre-hub",
              "alerts": [{
                "status": "firing",
                "labels": {"alertname": "KubePodCrashLooping", "severity": "critical",
                           "namespace": "payments", "pod": "payment-api-7d9f"},
                "annotations": {"summary": "Pod crash loop", "description": "payment-api restart ediyor"},
                "startsAt": "2026-01-01T10:00:00Z",
                "endsAt": "0001-01-01T00:00:00Z",
                "generatorURL": "https://console.example/monitoring",
                "fingerprint": "abc123"
              }]
            }
            """;

    private static final String RESOLVED = FIRING
            .replace("\"status\": \"firing\"", "\"status\": \"resolved\"")
            .replace("0001-01-01T00:00:00Z", "2026-01-01T10:15:00Z");

    @Autowired
    WebApplicationContext context;

    @Autowired
    IncidentRepository repository;

    @Autowired
    ApplicationEvents events;

    @Autowired
    AckLinkSigner signer;

    MockMvc mvc;

    @BeforeEach
    void setUp() {
        repository.deleteAll();
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilter(new ApiTokenFilter("test-token"), "/api/*")
                .build();
    }

    @Test
    void rejectsRequestsWithoutToken() throws Exception {
        mvc.perform(get("/api/v1/incidents")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/incidents").header("Authorization", "Bearer wrong"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void fullIncidentLifecycle() throws Exception {
        // 1) Alarm geldi -> olay acilir
        mvc.perform(post("/api/v1/alerts/alertmanager").header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON).content(FIRING))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.opened").value(1));

        // 2) Ayni alarm tekrar geldi -> yeni olay acilmaz
        mvc.perform(post("/api/v1/alerts/alertmanager").header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON).content(FIRING))
                .andExpect(jsonPath("$.opened").value(0))
                .andExpect(jsonPath("$.updated").value(1));

        assertThat(repository.count()).isEqualTo(1);
        long id = repository.findAll().get(0).getId();

        mvc.perform(get("/api/v1/incidents/" + id).header("Authorization", AUTH))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.alertName").value("KubePodCrashLooping"))
                .andExpect(jsonPath("$.service").value("payment-api-7d9f"))
                .andExpect(jsonPath("$.status").value("OPEN"));

        // 3) Muhendis ustlenir
        mvc.perform(post("/api/v1/incidents/" + id + "/acknowledge").header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"by\":\"ayse\"}"))
                .andExpect(jsonPath("$.status").value("ACKNOWLEDGED"))
                .andExpect(jsonPath("$.acknowledgedBy").value("ayse"));

        // 4) Alertmanager "resolved" gonderir -> olay kapanir
        mvc.perform(post("/api/v1/alerts/alertmanager").header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON).content(RESOLVED))
                .andExpect(jsonPath("$.resolved").value(1));

        mvc.perform(get("/api/v1/incidents/" + id).header("Authorization", AUTH))
                .andExpect(jsonPath("$.status").value("RESOLVED"))
                .andExpect(jsonPath("$.resolvedAt").value("2026-01-01T10:15:00Z"));

        // 5) Cozulmus olay ustlenilemez
        mvc.perform(post("/api/v1/incidents/" + id + "/acknowledge").header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"by\":\"ayse\"}"))
                .andExpect(status().isConflict());

        assertThat(events.stream(IncidentEvent.class).map(IncidentEvent::eventType))
                .containsExactly(IncidentEvent.Type.INCIDENT_OPENED,
                        IncidentEvent.Type.INCIDENT_ACKNOWLEDGED,
                        IncidentEvent.Type.INCIDENT_RESOLVED);

        mvc.perform(get("/api/v1/stats?days=36500").header("Authorization", AUTH))
                .andExpect(jsonPath("$.mttrMinutes").value(15.0))
                .andExpect(jsonPath("$.resolvedInWindow").value(1))
                .andExpect(jsonPath("$.bySeverity.critical").value(1))
                .andExpect(jsonPath("$.topServices[0].service").value("payment-api-7d9f"))
                .andExpect(jsonPath("$.topServices[0].count").value(1))
                .andExpect(jsonPath("$.perDay.length()").value(365));
    }

    @Test
    void acknowledgeViaSignedLink() throws Exception {
        mvc.perform(post("/api/v1/alerts/alertmanager").header("Authorization", AUTH)
                .contentType(MediaType.APPLICATION_JSON).content(FIRING));
        long id = repository.findAll().get(0).getId();
        String token = signer.sign(java.util.List.of(id));

        // GET sadece onay sayfasi: olay hala acik kalmali (e-posta tarayicilari linki acabilir)
        mvc.perform(get("/ack/" + token))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("KubePodCrashLooping")))
                .andExpect(content().string(containsString("<form method=\"post\"")));
        assertThat(repository.findById(id).orElseThrow().getStatus()).isEqualTo(IncidentStatus.OPEN);

        // Isim zorunlu
        mvc.perform(post("/ack/" + token).contentType(MediaType.APPLICATION_FORM_URLENCODED).param("by", " "))
                .andExpect(status().isBadRequest());

        // HTML kacisi: isim sayfaya ham yazilmamali
        mvc.perform(post("/ack/" + token).contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("by", "<b>ayse</b>"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("1 olay üstlenildi")))
                .andExpect(content().string(containsString("&lt;b&gt;ayse&lt;/b&gt;")));
        var incident = repository.findById(id).orElseThrow();
        assertThat(incident.getStatus()).isEqualTo(IncidentStatus.ACKNOWLEDGED);
        assertThat(incident.getAcknowledgedBy()).isEqualTo("<b>ayse</b>");

        // Ikinci kez: degisiklik yok
        mvc.perform(post("/ack/" + token).contentType(MediaType.APPLICATION_FORM_URLENCODED).param("by", "mehmet"))
                .andExpect(content().string(containsString("Zaten üstlenilmiş")));

        // Bozuk / imzasiz baglanti
        mvc.perform(get("/ack/" + token.replace('.', 'x'))).andExpect(status().isGone());
        mvc.perform(get("/ack/" + token + "x")).andExpect(status().isGone());
    }

    @Test
    void dailyReportPreview() throws Exception {
        mvc.perform(get("/api/v1/reports/daily")).andExpect(status().isUnauthorized());

        mvc.perform(post("/api/v1/alerts/alertmanager").header("Authorization", AUTH)
                .contentType(MediaType.APPLICATION_JSON).content(FIRING));

        mvc.perform(get("/api/v1/reports/daily?days=365").header("Authorization", AUTH))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.eventType").value("DAILY_REPORT"))
                .andExpect(jsonPath("$.title").value(containsString("SRE raporu (son 365 gün)")))
                .andExpect(jsonPath("$.text").value(containsString("Yeni olay: 1 (critical 1)")))
                .andExpect(jsonPath("$.text").value(containsString("1. payments/payment-api-7d9f - 1 olay")))
                .andExpect(jsonPath("$.text").value(containsString("ÜSTLENİLMEDİ")))
                .andExpect(jsonPath("$.incidents.length()").value(1));
    }

    @Test
    void acknowledgeRequiresActor() throws Exception {
        mvc.perform(post("/api/v1/alerts/alertmanager").header("Authorization", AUTH)
                .contentType(MediaType.APPLICATION_JSON).content(FIRING));
        long id = repository.findAll().get(0).getId();

        mvc.perform(post("/api/v1/incidents/" + id + "/acknowledge").header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"by\":\"\"}"))
                .andExpect(status().isBadRequest());
    }
}

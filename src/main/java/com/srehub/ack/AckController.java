package com.srehub.ack;

import static com.srehub.ack.HtmlPage.esc;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import com.srehub.incident.IncidentResponse;
import com.srehub.incident.IncidentService;
import com.srehub.incident.IncidentStatus;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;

/**
 * Bildirimlerdeki "Ustlen" baglantisi. API token'i gerektirmez; yetki imzali baglantidan gelir.
 *
 * GET sadece onay sayfasini gosterir, ustlenme POST ile yapilir: e-posta guvenlik tarayicilari
 * baglantilari otomatik actiginda olay yanlislikla ustlenilmesin.
 */
@Controller
@RequestMapping("/ack")
public class AckController {

    static final int MAX_NAME_LENGTH = 100;

    private final AckLinkSigner signer;
    private final IncidentService incidents;

    public AckController(AckLinkSigner signer, IncidentService incidents) {
        this.signer = signer;
        this.incidents = incidents;
    }

    @GetMapping(value = "/{token}", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> confirm(@PathVariable String token) {
        List<Long> ids = signer.verify(token).orElse(null);
        if (ids == null) {
            return invalidLink();
        }
        return html(HttpStatus.OK, formPage(token, load(ids), null));
    }

    @PostMapping(value = "/{token}", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE,
            produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> acknowledge(@PathVariable String token,
                                              @RequestParam(defaultValue = "") String by) {
        List<Long> ids = signer.verify(token).orElse(null);
        if (ids == null) {
            return invalidLink();
        }
        String name = by.strip();
        if (name.isEmpty() || name.length() > MAX_NAME_LENGTH) {
            return html(HttpStatus.BAD_REQUEST, formPage(token, load(ids),
                    "Lütfen adınızı girin (en fazla " + MAX_NAME_LENGTH + " karakter)."));
        }

        StringBuilder rows = new StringBuilder();
        int acknowledged = 0;
        for (Long id : ids) {
            String result;
            String css;
            String label = "#" + id;
            try {
                IncidentResponse before = incidents.get(id);
                label = describe(before);
                IncidentResponse after = incidents.acknowledge(id, name);
                if (before.status() == IncidentStatus.OPEN) {
                    result = "Üstlenildi";
                    css = "ok";
                    acknowledged++;
                } else {
                    result = "Zaten üstlenilmiş: " + after.acknowledgedBy();
                    css = "warn";
                }
            } catch (ResponseStatusException e) {
                boolean resolved = e.getStatusCode().value() == HttpStatus.CONFLICT.value();
                result = resolved ? "Çözülmüş, üstlenilemez" : "Bulunamadı";
                css = resolved ? "warn" : "err";
            }
            rows.append("<li>").append(label).append("<div class=\"").append(css).append("\">")
                    .append(esc(result)).append("</div></li>");
        }
        String body = """
                <h1>%s</h1>
                <p class="meta">Üstlenen: <strong>%s</strong>. Ekibe bildirim gönderilecek.</p>
                <ul>%s</ul>
                """.formatted(acknowledged > 0 ? "✅ " + acknowledged + " olay üstlenildi" : "Değişiklik yapılmadı",
                esc(name), rows);
        return html(HttpStatus.OK, HtmlPage.render("Olay üstlenildi", body));
    }

    private List<IncidentResponse> load(List<Long> ids) {
        List<IncidentResponse> found = new ArrayList<>();
        for (Long id : ids) {
            try {
                found.add(incidents.get(id));
            } catch (ResponseStatusException e) {
                // Silinmis olay: listede gosterilmez
            }
        }
        return found;
    }

    private static String formPage(String token, List<IncidentResponse> list, String error) {
        StringBuilder rows = new StringBuilder();
        for (IncidentResponse i : list) {
            rows.append("<li>").append(describe(i)).append("<div class=\"meta\">Durum: ")
                    .append(esc(statusText(i))).append("</div></li>");
        }
        boolean anyOpen = list.stream().anyMatch(i -> i.status() == IncidentStatus.OPEN);
        String form = anyOpen ? """
                <form method="post" action="/ack/%s">
                  <label for="by">Adınız</label>
                  <input id="by" name="by" maxlength="%d" required autocomplete="name" autofocus>
                  <button type="submit">Üstlen</button>
                </form>
                <script>
                  try {
                    const k = "srehub.name", f = document.forms[0], i = document.getElementById("by");
                    i.value = localStorage.getItem(k) || "";
                    f.addEventListener("submit", () => localStorage.setItem(k, i.value.trim()));
                  } catch (e) {}
                </script>
                """.formatted(esc(token), MAX_NAME_LENGTH)
                : "<p class=\"meta\">Bu bağlantıdaki olayların hepsi zaten üstlenilmiş veya çözülmüş.</p>";
        String body = """
                <h1>%s</h1>
                %s
                <ul>%s</ul>
                %s
                """.formatted(list.size() == 1 ? "Olayı üstlen" : list.size() + " olayı üstlen",
                error == null ? "" : "<p class=\"err\">" + esc(error) + "</p>", rows, form);
        return HtmlPage.render("Olay üstlen", body);
    }

    private static String describe(IncidentResponse i) {
        return "<strong>#%s %s</strong><div class=\"meta\">%s / %s · %s</div>".formatted(esc(i.id()),
                esc(i.alertName()), esc(i.namespace()), esc(i.service()), esc(Objects.toString(i.severity(), "-")));
    }

    private static String statusText(IncidentResponse i) {
        return switch (i.status()) {
            case OPEN -> "Açık, üstlenilmemiş";
            case ACKNOWLEDGED -> "Üstlenildi: " + i.acknowledgedBy();
            case RESOLVED -> "Çözüldü";
        };
    }

    private static ResponseEntity<String> invalidLink() {
        return html(HttpStatus.GONE, HtmlPage.render("Bağlantı geçersiz", """
                <h1>Bağlantı geçersiz</h1>
                <p>Bu bağlantı geçersiz veya süresi dolmuş (bağlantılar 7 gün geçerlidir).
                Olayı panelden üstlenebilirsiniz.</p>
                """));
    }

    private static ResponseEntity<String> html(HttpStatus status, String body) {
        return ResponseEntity.status(status).contentType(new MediaType(MediaType.TEXT_HTML,
                java.nio.charset.StandardCharsets.UTF_8)).body(body);
    }
}

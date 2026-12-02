package com.srehub.ack;

import org.springframework.web.util.HtmlUtils;

/** Ustlen sayfalari icin sade, acik/koyu temaya uyan HTML iskeleti. */
final class HtmlPage {

    private HtmlPage() {
    }

    static String esc(Object value) {
        // UTF-8 modunda yalnizca < > & " ' kacirilir; Turkce harfler oldugu gibi kalir
        return value == null ? "-" : HtmlUtils.htmlEscape(value.toString(), "UTF-8");
    }

    static String render(String title, String body) {
        return """
                <!doctype html>
                <html lang="tr">
                <head>
                <meta charset="utf-8">
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <meta name="robots" content="noindex">
                <title>%s</title>
                <style>
                  :root { --bg:#f6f7f9; --card:#fff; --text:#1d2330; --muted:#5f6b7a; --border:#dde2e8;
                          --accent:#2f6fde; --ok:#1f8a4c; --warn:#b26b00; --err:#c4372c; }
                  @media (prefers-color-scheme: dark) {
                    :root { --bg:#14171c; --card:#1d2128; --text:#e6e9ee; --muted:#9aa4b2; --border:#2e343d;
                            --accent:#6ea0ff; --ok:#4cc483; --warn:#f0a63a; --err:#ff7a6e; }
                  }
                  * { box-sizing: border-box; }
                  body { margin:0; background:var(--bg); color:var(--text);
                         font:15px/1.5 system-ui, -apple-system, "Segoe UI", Roboto, sans-serif; }
                  main { max-width:560px; margin:40px auto; padding:0 16px; }
                  .card { background:var(--card); border:1px solid var(--border); border-radius:12px; padding:24px; }
                  h1 { font-size:20px; margin:0 0 16px; }
                  ul { list-style:none; padding:0; margin:0 0 20px; }
                  li { padding:10px 0; border-top:1px solid var(--border); }
                  li:first-child { border-top:0; }
                  .meta { color:var(--muted); font-size:13px; }
                  label { display:block; font-weight:600; margin-bottom:6px; }
                  input { width:100%%; padding:10px 12px; font:inherit; color:var(--text); background:var(--bg);
                          border:1px solid var(--border); border-radius:8px; }
                  button { margin-top:12px; width:100%%; padding:11px; font:inherit; font-weight:600; color:#fff;
                           background:var(--accent); border:0; border-radius:8px; cursor:pointer; }
                  .ok { color:var(--ok); } .warn { color:var(--warn); } .err { color:var(--err); }
                  a { color:var(--accent); }
                  footer { margin-top:16px; font-size:13px; color:var(--muted); text-align:center; }
                </style>
                </head>
                <body><main><div class="card">%s</div>
                <footer><a href="/">SRE Hub paneli</a></footer></main></body>
                </html>
                """.formatted(esc(title), body);
    }
}

package com.browntowndev.enclave.core.infrastructure.data.office

private val SIX_HEX_COLOR_PATTERN: Regex = Regex("^[0-9A-Fa-f]{6}$")

/** Escapes all HTML-significant characters so untrusted document text can never inject markup. */
internal fun escapeHtml(text: String): String =
    buildString(text.length) {
        text.forEach { ch ->
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&#39;")
                else -> append(ch)
            }
        }
    }

/** Validates a 6-digit hex color (without `#`) and returns `#RRGGBB`, or null if unsafe/auto. */
internal fun sanitizeHexColor(raw: String?): String? {
    val cleaned = raw?.trim()?.removePrefix("#") ?: return null
    if (!SIX_HEX_COLOR_PATTERN.matches(cleaned)) return null
    return "#${cleaned.uppercase()}"
}

/** Wraps rendered Office HTML body markup in a self-contained, script-free themed document. */
internal fun wrapOfficeHtmlDocument(
    title: String,
    extraCss: String,
    bodyHtml: String,
): String =
    buildString {
        append("<!DOCTYPE html><html lang=\"en\"><head>")
        append("<meta charset=\"utf-8\">")
        append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">")
        append("<title>").append(escapeHtml(title)).append("</title>")
        append("<style>")
        append(BASE_OFFICE_CSS)
        append(extraCss)
        append("</style>")
        append("</head><body>")
        append(bodyHtml)
        append("</body></html>")
    }

private const val BASE_OFFICE_CSS: String =
    ":root{" +
        "--enclave-bg:#F4F4F8;--enclave-surface:#FFFFFF;--enclave-surface-sunken:#ECECF2;" +
        "--enclave-text:#18181B;--enclave-text-muted:#52525B;--enclave-border:#D4D4D8;--enclave-accent:#4F46E5;" +
        "}" +
        "@media (prefers-color-scheme: dark){:root{" +
        "--enclave-bg:#0D0E11;--enclave-surface:#17181E;--enclave-surface-sunken:#121318;" +
        "--enclave-text:#F4F4F5;--enclave-text-muted:#A1A1AA;--enclave-border:#2E303A;--enclave-accent:#818CF8;" +
        "}}" +
        "*{box-sizing:border-box;}" +
        "body{margin:0;padding:16px;background:var(--enclave-bg);color:var(--enclave-text);" +
        "font-family:system-ui,-apple-system,Roboto,sans-serif;font-size:15px;line-height:1.6;" +
        "word-wrap:break-word;overflow-wrap:break-word;}" +
        "h1,h2,h3,h4,h5,h6{margin:1.2em 0 0.5em;line-height:1.3;font-weight:600;color:var(--enclave-text);}" +
        "h1{font-size:1.5em;}h2{font-size:1.3em;}h3{font-size:1.15em;}" +
        "p{margin:0 0 0.75em;}" +
        "ul,ol{margin:0 0 0.75em;padding-left:1.5em;}li{margin:0.2em 0;}" +
        "code{font-family:monospace;font-size:0.9em;background:var(--enclave-surface-sunken);padding:1px 4px;border-radius:4px;}" +
        "img{max-width:100%;height:auto;border-radius:6px;margin:8px 0;}" +
        ".table-wrap{overflow-x:auto;margin:12px 0;border:1px solid var(--enclave-border);border-radius:8px;}" +
        "table{border-collapse:collapse;width:100%;background:var(--enclave-surface);font-size:0.92em;}" +
        "th,td{border:1px solid var(--enclave-border);padding:8px 10px;text-align:left;vertical-align:top;}" +
        "th{background:var(--enclave-surface-sunken);font-weight:600;}" +
        ".doc-link{color:var(--enclave-accent);text-decoration:underline;}" +
        ".page-break{border:0;border-top:1px dashed var(--enclave-border);margin:20px 0;}" +
        ".empty-note,.truncation-note{color:var(--enclave-text-muted);font-style:italic;font-size:0.9em;}" +
        ".footnote-ref{font-size:0.75em;vertical-align:super;color:var(--enclave-accent);}" +
        ".footnotes{margin-top:24px;padding-top:12px;border-top:1px solid var(--enclave-border);" +
        "font-size:0.88em;color:var(--enclave-text-muted);}"

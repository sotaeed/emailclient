package ua.kpi.mailclient.ui;

import ua.kpi.mailclient.domain.EmailMessage;

import java.util.regex.Pattern;

/** Очищення HTML листа перед показом у WebView. */
public final class HtmlContent {
    private static final Pattern SCRIPT = Pattern.compile("(?is)<script\\b[^>]*>.*?</script\\s*>");
    private static final Pattern META_REFRESH = Pattern.compile("(?is)<meta\\b[^>]*http-equiv\\s*=\\s*[\"']?refresh[^>]*>");
    private static final Pattern EVENT_HANDLER = Pattern.compile("(?i)\\son[a-z]+\\s*=\\s*(\"[^\"]*\"|'[^']*'|[^\\s>]+)");
    private static final Pattern JS_URL = Pattern.compile("(?i)(href|src)\\s*=\\s*([\"']?)\\s*javascript:");

    private static final Pattern REMOTE_ATTR = Pattern.compile("(?i)(\\s)(src|background|poster)\\s*=\\s*([\"']?)\\s*(https?:|//)");
    private static final Pattern SRCSET = Pattern.compile("(?i)\\ssrcset\\s*=\\s*(\"[^\"]*\"|'[^']*'|[^\\s>]+)");
    private static final Pattern REMOTE_URL = Pattern.compile("(?i)url\\(\\s*([\"']?)\\s*(https?:|//)");
    private static final Pattern LINK_TAG = Pattern.compile("(?is)<link\\b[^>]*>");
    private static final Pattern CSS_IMPORT = Pattern.compile("(?i)@import[^;]*;");
    private static final Pattern REMOTE_ANY = Pattern.compile(
            "(?i)((src|background|poster|srcset)\\s*=\\s*[\"']?\\s*(https?:|//))|(url\\(\\s*[\"']?\\s*(https?:|//))|(<link\\b)|(@import)");
    private static final Pattern HEAD_OPEN = Pattern.compile("(?i)<head\\b[^>]*>");
    private static final Pattern HTML_OPEN = Pattern.compile("(?i)<html\\b[^>]*>");

    private static final String CSP_BLOCKED = "default-src 'none'; style-src 'unsafe-inline'; img-src data:; font-src data:";
    private static final String CSP_ALLOWED = "default-src 'none'; style-src * 'unsafe-inline'; img-src * data:; font-src * data:";

    private static final String STYLE = "body{font-family:'Segoe UI',sans-serif;font-size:13px;color:#202020;margin:8px;}"
            + "pre{white-space:pre-wrap;word-wrap:break-word;font-family:inherit;margin:0;}"
            + ".info{color:#666666;font-style:italic;}";

    private HtmlContent() {
    }

    public static String of(EmailMessage m) {
        return of(m, false);
    }

    public static String of(EmailMessage m, boolean allowRemote) {
        if (m.htmlBody() != null && !m.htmlBody().isBlank()) {
            String html = sanitize(m.htmlBody());
            if (!allowRemote) {
                html = blockRemote(html);
            }
            return withPolicy(html, allowRemote ? CSP_ALLOWED : CSP_BLOCKED);
        }
        String text = m.textBody() == null ? "" : m.textBody();
        return page("<pre>" + escape(text) + "</pre>");
    }

    public static String info(String message) {
        return page("<p class=\"info\">" + escape(message) + "</p>");
    }

    public static boolean hasRemoteContent(EmailMessage m) {
        return m.htmlBody() != null && REMOTE_ANY.matcher(m.htmlBody()).find();
    }

    static String blockRemote(String html) {
        String s = LINK_TAG.matcher(html).replaceAll("");
        s = CSS_IMPORT.matcher(s).replaceAll("");
        s = SRCSET.matcher(s).replaceAll("");
        s = REMOTE_ATTR.matcher(s).replaceAll("$1data-blocked-$2=$3$4");
        return REMOTE_URL.matcher(s).replaceAll("url($1blocked:");
    }

    static String withPolicy(String html, String policy) {
        String meta = "<meta http-equiv=\"Content-Security-Policy\" content=\"" + policy + "\">";
        java.util.regex.Matcher head = HEAD_OPEN.matcher(html);
        if (head.find()) {
            return html.substring(0, head.end()) + meta + html.substring(head.end());
        }
        java.util.regex.Matcher root = HTML_OPEN.matcher(html);
        if (root.find()) {
            return html.substring(0, root.end()) + "<head>" + meta + "</head>" + html.substring(root.end());
        }
        return meta + html;
    }

    static String sanitize(String html) {
        String s = SCRIPT.matcher(html).replaceAll("");
        s = META_REFRESH.matcher(s).replaceAll("");
        s = EVENT_HANDLER.matcher(s).replaceAll("");
        return JS_URL.matcher(s).replaceAll("$1=$2#");
    }

    static String escape(String text) {
        StringBuilder sb = new StringBuilder(text.length() + 16);
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '<' -> sb.append("&lt;");
                case '>' -> sb.append("&gt;");
                case '&' -> sb.append("&amp;");
                case '"' -> sb.append("&quot;");
                default -> sb.append(c);
            }
        }
        return sb.toString();
    }

    private static String page(String body) {
        return "<!DOCTYPE html><html><head><meta charset=\"UTF-8\"><meta http-equiv=\"Content-Security-Policy\" content=\""
                + CSP_BLOCKED + "\"><style>" + STYLE + "</style></head><body>" + body + "</body></html>";
    }
}

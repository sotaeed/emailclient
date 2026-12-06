package ua.kpi.mailclient.ui;

import org.junit.jupiter.api.Test;
import ua.kpi.mailclient.domain.EmailMessage;
import ua.kpi.mailclient.domain.MessageBuilder;
import ua.kpi.mailclient.domain.MessageState;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HtmlContentTest {
    private static EmailMessage message(String text, String html) {
        return new MessageBuilder().state(MessageState.RECEIVED).textBody(text).htmlBody(html).bodyLoaded(true).restore();
    }

    @Test
    void scriptsEventHandlersAndRedirectsAreRemoved() {
        String html = HtmlContent.of(message(null, "<html><head><meta http-equiv=\"refresh\" content=\"0;url=http://evil\">"
                + "<script>alert(1)</script></head><body><img src=x onerror=\"alert(2)\">"
                + "<a href=\"javascript:alert(3)\">посилання</a><p onclick='x()'>Текст</p></body></html>"));
        assertFalse(html.toLowerCase().contains("<script"));
        assertFalse(html.contains("refresh"));
        assertFalse(html.contains("onerror"));
        assertFalse(html.contains("onclick"));
        assertFalse(html.contains("javascript:"));
        assertTrue(html.contains("Текст"));
        assertTrue(html.contains("посилання"));
    }

    @Test
    void plainTextIsEscaped() {
        String html = HtmlContent.of(message("<b>не жирний</b> & \"лапки\"", null));
        assertTrue(html.contains("&lt;b&gt;не жирний&lt;/b&gt; &amp; &quot;лапки&quot;"));
        assertFalse(html.contains("<b>"));
    }

    @Test
    void htmlVersionIsPreferredOverText() {
        String html = HtmlContent.of(message("текст", "<p>розмітка</p>"));
        assertTrue(html.contains("<p>розмітка</p>"));
        assertFalse(html.contains("текст"));
    }

    @Test
    void remoteImagesAreBlockedUntilAllowed() {
        EmailMessage m = message(null, "<html><head><link rel=\"stylesheet\" href=\"https://evil/x.css\"></head>"
                + "<body style=\"background:url('https://track/bg.png')\"><img src=\"https://track/pixel.gif\">"
                + "<img src=\"data:image/png;base64,AAAA\"><p>Текст</p></body></html>");
        assertTrue(HtmlContent.hasRemoteContent(m));

        String blocked = HtmlContent.of(m);
        assertFalse(blocked.contains("<img src=\"https://track/pixel.gif\""));
        assertTrue(blocked.contains("data-blocked-src=\"https://track/pixel.gif\""));
        assertFalse(blocked.contains("url('https:"));
        assertFalse(blocked.contains("<link"));
        assertTrue(blocked.contains("data:image/png;base64,AAAA"));
        assertTrue(blocked.contains("Content-Security-Policy"));
        assertTrue(blocked.contains("img-src data:"));

        String allowed = HtmlContent.of(m, true);
        assertTrue(allowed.contains("<img src=\"https://track/pixel.gif\""));
        assertTrue(allowed.contains("img-src * data:"));
    }

    @Test
    void messagesWithoutRemoteContentDoNotShowTheButton() {
        assertFalse(HtmlContent.hasRemoteContent(message(null, "<p>Лише <a href=\"https://kpi.ua\">посилання</a></p>")));
        assertFalse(HtmlContent.hasRemoteContent(message("текст", null)));
    }
}

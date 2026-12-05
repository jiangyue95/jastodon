package com.yue.jastodon.federation.html;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HtmlSanitizerTest {

    private static final String LINK_END = " target=\"_blank\" rel=\"nofollow noopener noreferrer\">";

    @Test
    void keepsAMastodonMention() {
        String html = "<p><span class='h-card' translate='no'><a href='https://mastodon.social/@alice' "
                + "class='u-url mention'>@<span>alice</span></a></span> hello</p>";

        assertThat(HtmlSanitizer.sanitize(html)).isEqualTo("<p><span class=\"h-card\" translate=\"no\">"
                + "<a href=\"https://mastodon.social/&#64;alice\" class=\"u-url mention\""
                + LINK_END
                + "&#64;alice</a></span> hello</p>");
    }

    @Test
    void replacesTheRelOfAHashtagLink() {
        String html = "<a href='https://mastodon.social/tags/java' class='mention hashtag' rel='tag'>"
                + "#<span>java</span></a>";

        assertThat(HtmlSanitizer.sanitize(html))
                .isEqualTo("<a href=\"https://mastodon.social/tags/java\" class=\"mention hashtag\""
                        + LINK_END + "#java</a>");
    }

    @Test
    void keepsTextFormatting() {
        String html = "<p>a<br>b</p><blockquote><p>q</p></blockquote><pre><code>x</code></pre>"
                + "<p><del>d</del><s>s</s><b>b</b><strong>st</strong><i>i</i><em>em</em><u>u</u></p>";

        assertThat(HtmlSanitizer.sanitize(html)).isEqualTo(
                "<p>a<br />b</p><blockquote><p>q</p></blockquote><pre><code>x</code></pre>"
                        + "<p><del>d</del><s>s</s><b>b</b><strong>st</strong><i>i</i><em>em</em><u>u</u></p>");
    }

    @Test
    void keepsLists() {
        String html = "<ol start='3' reversed><li value='5'>a</li></ol><ul><li>b</li></ul>";

        assertThat(HtmlSanitizer.sanitize(html)).isEqualTo(
                "<ol start=\"3\" reversed=\"reversed\"><li value=\"5\">a</li></ol><ul><li>b</li></ul>");
    }

    @Test
    void keepsRubyAnnotations() {
        String html = "<ruby>漢<rp>(</rp><rt>kan</rt><rp>)</rp></ruby>";

        assertThat(HtmlSanitizer.sanitize(html)).isEqualTo(html);
    }

    @Test
    void keepsTheLanguage() {
        assertThat(HtmlSanitizer.sanitize("<p lang='en'>hi</p>"))
                .isEqualTo("<p lang=\"en\">hi</p>");
    }

    @Test
    void keepsMastodonsLinkShortening() {
        String html = "<a href='https://example.com/very/long/path' rel='nofollow noopener' target='_blank'>"
                + "<span class='invisible'>https://</span><span class='ellipsis'>example.com/very</span>"
                + "<span class='invisible'>/long/path</span></a>";

        assertThat(HtmlSanitizer.sanitize(html)).isEqualTo(
                "<a href=\"https://example.com/very/long/path\"" + LINK_END
                        + "<span class=\"invisible\">https://</span><span class=\"ellipsis\">example.com/very</span>"
                        + "<span class=\"invisible\">/long/path</span></a>");
    }

    @Test
    void keepsOnlyMastodonClasses() {
        String html = "<p class='note mention foo h-entry mentions'>x</p>";

        assertThat(HtmlSanitizer.sanitize(html)).isEqualTo("<p class=\"mention h-entry\">x</p>");
    }

    @Test
    void dropsASpanWhoseClassesAreAllRemoved() {
        assertThat(HtmlSanitizer.sanitize("<p><span class='note'>x</span></p>"))
                .isEqualTo("<p>x</p>");
    }

    @Test
    void keepsOnlyTranslateNo() {
        String html = "<span translate='no'>a</span><span translate='yes'>b</span>";

        assertThat(HtmlSanitizer.sanitize(html)).isEqualTo("<span translate=\"no\">a</span>b");
    }

    @Test
    void turnsHeadingsIntoParagraphs() {
        assertThat(HtmlSanitizer.sanitize("<h1>Title</h1><p>x</p>"))
                .isEqualTo("<p>Title</p><p>x</p>");
    }

    @Test
    void dropsUnknownElementsButKeepsTheirText() {
        assertThat(HtmlSanitizer.sanitize("<div><p>x</p>y</div>")).isEqualTo("<p>x</p>y");
    }

    @Test
    void keepsAnUppercaseHttpsLink() {
        assertThat(HtmlSanitizer.sanitize("<a href='HTTPS://example.com/'>x</a>"))
                .isEqualTo("<a href=\"HTTPS://example.com/\"" + LINK_END + "x</a>");
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @ValueSource(strings = {
            "/following",
            "?x=1",
            "#top",
            "example.com",
            "//evil.example/",
            "gemini://example.com/",
            "mailto:alice@example.com",
    })
    void turnsANonAbsoluteLinkIntoText(String href) {
        assertThat(HtmlSanitizer.sanitize("<a href='" + href + "'>click</a>")).isEqualTo("click");
    }

    @Test
    void replacesTheLinkTarget() {
        assertThat(HtmlSanitizer.sanitize("<a href='https://example.com/' target='_self'>x</a>"))
                .isEqualTo("<a href=\"https://example.com/\"" + LINK_END + "x</a>");
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("attacks")
    void removesAttacks(String html, String expected) {
        assertThat(HtmlSanitizer.sanitize(html)).isEqualTo(expected);
    }

    static Stream<Arguments> attacks() {
        return Stream.of(
                Arguments.of("<script>alert(1)</script>", ""),
                Arguments.of("<p>a<script>alert(1)</script>b</p>", "<p>ab</p>"),
                Arguments.of("<img src='x' onerror='alert(1)'>", ""),
                Arguments.of("<svg onload='alert(1)'><circle /></svg>", ""),
                Arguments.of("<iframe src='https://evil.example/'></iframe>", ""),
                Arguments.of("<a href='javascript:alert(1)'>x</a>", "x"),
                Arguments.of("<a href='JaVaScRiPt:alert(1)'>x</a>", "x"),
                Arguments.of("<a href='&#106;avascript:alert(1)'>x</a>", "x"),
                Arguments.of("<a href=' javascript:alert(1)'>x</a>", "x"),
                Arguments.of("<a href='java&#9;script:alert(1)'>x</a>", "x"),
                Arguments.of("<a href='data:text/html,alert(1)'>x</a>", "x"),
                Arguments.of("<a href='https://example.com/' onmouseover='alert(1)'>x</a>",
                        "<a href=\"https://example.com/\"" + LINK_END + "x</a>"),
                Arguments.of("<p onclick='alert(1)'>x</p>", "<p>x</p>"),
                Arguments.of("<p style='color: red'>x</p>", "<p>x</p>"),
                Arguments.of("<style>p { color: red }</style><p>x</p>", "<p>x</p>"),
                Arguments.of("<p>a<!-- hidden -->b</p>", "<p>ab</p>"),
                Arguments.of("<p><b>x", "<p><b>x</b></p>"));
    }

    @Test
    void returnsAnEmptyStringForEmptyInput() {
        assertThat(HtmlSanitizer.sanitize("")).isEmpty();
    }

    @Test
    void escapesPlainText() {
        assertThat(HtmlSanitizer.sanitize("a < b & c")).isEqualTo("a &lt; b &amp; c");
    }

    @Test
    void rejectsNull() {
        assertThatThrownBy(() -> HtmlSanitizer.sanitize(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Untrusted HTML must not be null");
    }
}

package com.yue.jastodon.federation.html;

import org.owasp.html.AttributePolicy;
import org.owasp.html.ElementPolicy;
import org.owasp.html.HtmlPolicyBuilder;
import org.owasp.html.PolicyFactory;

import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public final class HtmlSanitizer {

    private static final Pattern HTML_WHITESPACE = Pattern.compile("[ \\t\\n\\f\\r]+");
    private static final Pattern MICROFORMAT_CLASS = Pattern.compile("^(h|p|u|dt|e)-");
    private static final Set<String> SEMANTIC_CLASSES =
            Set.of("mention", "hashtag", "ellipsis", "invisible", "quote-inline");

    private static final AttributePolicy CLASS_POLICY = (elementName, attributeName, value) -> {
        String kept = HTML_WHITESPACE.splitAsStream(value)
                .filter(HtmlSanitizer::isAllowedClass)
                .collect(Collectors.joining(" "));
        return kept.isEmpty() ? null : kept;
    };

    private static final AttributePolicy ABSOLUTE_HTTP_URL = (elementName, attributeName, value) ->
            startsWithIgnoreCase(value, "http://") || startsWithIgnoreCase(value, "https://") ? value : null;

    private static final ElementPolicy LINK_POLICY = (elementName, attributes) -> {
        if (!hasAttribute(attributes, "href")) {
            return null;
        }
        attributes.add("target");
        attributes.add("_blank");
        return elementName;
    };

    private static final PolicyFactory POLICY = new HtmlPolicyBuilder()
            .allowElements("p", "br", "span", "a", "del", "s", "pre", "blockquote", "code", "b",
                    "strong", "u", "i", "em", "ul", "ol", "li", "ruby", "rt", "rp")
            .allowElements((elementName, attributes) -> "p", "h1", "h2", "h3", "h4",
                    "h5", "h6")
            .allowElements(LINK_POLICY, "a")
            .allowAttributes("lang").globally()
            .allowAttributes("class").matching(CLASS_POLICY).onElements("a", "span", "p")
            .allowAttributes("translate").matching("no"::equals).onElements("a", "span")
            .allowAttributes("href").matching(ABSOLUTE_HTTP_URL).onElements("a")
            .allowUrlProtocols("http", "https")
            .allowAttributes("start", "reversed").onElements("ol")
            .allowAttributes("value").onElements("li")
            .requireRelsOnLinks("nofollow")
            .toFactory();

    private HtmlSanitizer() {
    }

    public static String sanitize(String untrustedHtml) {
        if (untrustedHtml == null) {
            throw new IllegalArgumentException("Untrusted HTML must not be null");
        }
        return POLICY.sanitize(untrustedHtml);
    }

    private static boolean isAllowedClass(String name) {
        return SEMANTIC_CLASSES.contains(name) || MICROFORMAT_CLASS.matcher(name).find();
    }

    private static boolean startsWithIgnoreCase(String value, String prefix) {
        return value.regionMatches(true, 0, prefix, 0, prefix.length());
    }

    private static boolean hasAttribute(List<String> attributes, String name) {
        for (int i = 0; i < attributes.size(); i += 2) {
            if (attributes.get(i).equals(name)) {
                return true;
            }
        }
        return false;
    }
}

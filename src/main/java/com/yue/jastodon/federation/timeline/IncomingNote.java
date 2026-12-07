package com.yue.jastodon.federation.timeline;

import java.net.URI;
import java.time.Instant;

public record IncomingNote(URI uri, URI url, String summary, String untrustedHtml, Instant published) {
}

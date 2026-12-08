package com.yue.jastodon.federation.timeline;

import java.net.URI;
import java.time.Instant;

public record IncomingNote(URI uri, URI url, String summary, String untrustedHtml, Instant published) {

    public IncomingNote {
        if (uri == null) {
            throw new IllegalArgumentException("Incoming note uri must not be null");
        }

        if (untrustedHtml == null || untrustedHtml.isBlank()) {
            throw new IllegalArgumentException("Incoming note HTML must not be blank");
        }
    }
}

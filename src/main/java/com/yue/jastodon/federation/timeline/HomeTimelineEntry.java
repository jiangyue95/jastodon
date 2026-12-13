package com.yue.jastodon.federation.timeline;

import java.net.URI;
import java.time.Instant;
import java.util.UUID;

sealed interface HomeTimelineEntry {

    UUID id();

    Instant published();

    record LocalEntry(UUID id, String content, Instant published) implements HomeTimelineEntry {
    }

    record RemoteEntry(UUID id,
                       URI uri,
                       URI url,
                       String summary,
                       String untrustedHtml,
                       Instant published,
                       Author author) implements HomeTimelineEntry {

        record Author(String acct, String name, URI avatarUrl) {
        }
    }
}

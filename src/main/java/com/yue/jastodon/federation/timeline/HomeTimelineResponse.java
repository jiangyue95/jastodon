package com.yue.jastodon.federation.timeline;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

record HomeTimelineResponse(List<Item> items, String next) {

    record Item(
            UUID id,
            String content,
            String summary,
            Instant published,
            URI url,
            AuthorResponse author) {
    }

    record AuthorResponse(String acct, String name, URI avatarUrl) {
    }

    static HomeTimelineResponse of(HomeTimelinePage page, AuthorResponse ownAuthor) {
        return new HomeTimelineResponse(List.of(), null);
    }
}

package com.yue.jastodon.federation.timeline;

import com.yue.jastodon.federation.html.HtmlSanitizer;
import com.yue.jastodon.federation.note.NoteContentRenderer;
import com.yue.jastodon.federation.note.NoteCursor;
import com.yue.jastodon.federation.timeline.HomeTimelineEntry.LocalEntry;
import com.yue.jastodon.federation.timeline.HomeTimelineEntry.RemoteEntry;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

record HomeTimelineResponse(List<Item> items, String next) {

    record Item(
            UUID id,
            String content,
            String summary,
            Instant published,
            URI url,
            Long likeCount,
            AuthorResponse author) {
    }

    record AuthorResponse(String acct, String name, URI avatarUrl) {
    }

    static HomeTimelineResponse of(HomeTimelinePage page, AuthorResponse ownAuthor) {
        List<Item> items = page.entries().stream()
                .map(entry -> toItem(entry, ownAuthor, page.likeCounts()))
                .toList();
        String next = page.next().map(NoteCursor::encode).orElse(null);
        return new HomeTimelineResponse(items, next);
    }

    private static Item toItem(HomeTimelineEntry entry, AuthorResponse ownAuthor, Map<UUID, Long> likeCounts) {
        return switch (entry) {
            case LocalEntry local -> new Item(
                    local.id(),
                    NoteContentRenderer.render(local.content()),
                    null,
                    local.published(),
                    null,
                    likeCounts.getOrDefault(local.id(), 0L),
                    ownAuthor);
            case RemoteEntry remote -> new Item(
                    remote.id(),
                    HtmlSanitizer.sanitize(remote.untrustedHtml()),
                    remote.summary(),
                    remote.published(),
                    remote.url() != null ? remote.url() : httpsOrNull(remote.uri()),
                    null,
                    new AuthorResponse(
                            remote.author().acct(),
                            remote.author().name(),
                            remote.author().avatarUrl()));
        };
    }

    private static URI httpsOrNull(URI uri) {
        return "https".equalsIgnoreCase(uri.getScheme()) ? uri : null;
    }
}

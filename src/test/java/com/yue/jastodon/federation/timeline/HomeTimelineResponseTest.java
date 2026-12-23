package com.yue.jastodon.federation.timeline;

import com.yue.jastodon.federation.note.NoteCursor;
import com.yue.jastodon.federation.timeline.HomeTimelineEntry.LocalEntry;
import com.yue.jastodon.federation.timeline.HomeTimelineEntry.RemoteEntry;
import com.yue.jastodon.federation.timeline.HomeTimelineEntry.RemoteEntry.Author;
import com.yue.jastodon.federation.timeline.HomeTimelineResponse.AuthorResponse;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.JsonNode;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class HomeTimelineResponseTest {

    private static final UUID LOCAL_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID REMOTE_ID = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final URI ALICE_NOTE = URI.create("https://mastodon.example/users/alice/statuses/1");
    private static final URI ALICE_NOTE_URL = URI.create("https://mastodon.example/@alice/1");
    private static final URI ALICE_AVATAR = URI.create("https://files.mastodon.example/avatars/alice.png");
    private static final Instant T10 = Instant.parse("2026-10-07T10:00:00Z");
    private static final AuthorResponse ME = new AuthorResponse(
            "yue@jastodon.test", "yue", URI.create("https://media.jastodon.test/avatars/me.png"));

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Test
    void mapsMyOwnNoteToRenderedHtmlWithMeAsTheAuthor() {
        HomeTimelinePage page = new HomeTimelinePage(
                List.of(new LocalEntry(LOCAL_ID, "a < b\nc", T10)), Optional.empty(), Map.of(LOCAL_ID, 2L));

        assertThat(json(HomeTimelineResponse.of(page, ME))).isEqualTo(jsonMapper.readTree("""
                {
                  "items": [
                    {
                      "id": "11111111-1111-4111-8111-111111111111",
                      "content": "<p>a &lt; b<br />c</p>",
                      "summary": null,
                      "published": "2026-10-07T10:00:00Z",
                      "url": null,
                      "likeCount": 2,
                      "author": {
                        "acct": "yue@jastodon.test",
                        "name": "yue",
                        "avatarUrl": "https://media.jastodon.test/avatars/me.png"
                      }
                    }
                  ],
                  "next": null
                }
                """));
    }

    @Test
    void myNoteWithoutLikesHasALikeCountOfZero() {
        HomeTimelinePage page = new HomeTimelinePage(
                List.of(new LocalEntry(LOCAL_ID, "hello", T10)), Optional.empty(), Map.of());

        assertThat(HomeTimelineResponse.of(page, ME).items().getFirst().likeCount()).isEqualTo(0L);
    }

    @Test
    void mapsARemoteNoteToSanitisedHtmlWithItsAuthor() {
        HomeTimelinePage page = new HomeTimelinePage(List.of(new RemoteEntry(
                REMOTE_ID,
                ALICE_NOTE,
                ALICE_NOTE_URL,
                "Spoilers",
                "<p>Hello <script>alert(1)</script><b>world</b></p>",
                T10,
                new Author("alice@mastodon.example", "Alice", ALICE_AVATAR))),
                Optional.empty(),
                Map.of());

        assertThat(json(HomeTimelineResponse.of(page, ME))).isEqualTo(jsonMapper.readTree("""
                {
                  "items": [
                    {
                      "id": "33333333-3333-4333-8333-333333333333",
                      "content": "<p>Hello <b>world</b></p>",
                      "summary": "Spoilers",
                      "published": "2026-10-07T10:00:00Z",
                      "url": "https://mastodon.example/@alice/1",
                      "likeCount": null,
                      "author": {
                        "acct": "alice@mastodon.example",
                        "name": "Alice",
                        "avatarUrl": "https://files.mastodon.example/avatars/alice.png"
                      }
                    }
                  ],
                  "next": null
                }
                """));
    }

    @Test
    void remoteUrlFallsBackToTheUri() {
        HomeTimelinePage page = new HomeTimelinePage(List.of(new RemoteEntry(
                REMOTE_ID,
                ALICE_NOTE,
                null,
                null,
                "<p>Hello</p>",
                T10,
                new Author("alice@mastodon.example", null, null))),
                Optional.empty(),
                Map.of());

        assertThat(json(HomeTimelineResponse.of(page, ME))).isEqualTo(jsonMapper.readTree("""
                {
                  "items": [
                    {
                      "id": "33333333-3333-4333-8333-333333333333",
                      "content": "<p>Hello</p>",
                      "summary": null,
                      "published": "2026-10-07T10:00:00Z",
                      "url": "https://mastodon.example/users/alice/statuses/1",
                      "likeCount": null,
                      "author": {
                        "acct": "alice@mastodon.example",
                        "name": null,
                        "avatarUrl": null
                      }
                    }
                  ],
                  "next": null
                }
                """));
    }

    @Test
    void hasNoUrlWhenTheUriIsNotHttps() {
        HomeTimelinePage page = new HomeTimelinePage(List.of(new RemoteEntry(
                REMOTE_ID,
                URI.create("javascript://mastodon.example/%0aalert(1)"),
                null,
                null,
                "<p>Hello</p>",
                T10,
                new Author("alice@mastodon.example", null, null))),
                Optional.empty(),
                Map.of());

        assertThat(HomeTimelineResponse.of(page, ME).items().getFirst().url()).isNull();
    }

    @Test
    void nextIsTheEncodedCursor() {
        HomeTimelinePage page = new HomeTimelinePage(
                List.of(new LocalEntry(LOCAL_ID, "first", T10)), Optional.of(new NoteCursor(T10, LOCAL_ID)), Map.of());

        assertThat(HomeTimelineResponse.of(page, ME).next())
                .isEqualTo("MjAyNi0xMC0wN1QxMDowMDowMFp8MTExMTExMTEtMTExMS00MTExLTgxMTEtMTExMTExMTExMTEx");
    }

    private JsonNode json(HomeTimelineResponse response) {
        return jsonMapper.readTree(jsonMapper.writeValueAsString(response));
    }
}

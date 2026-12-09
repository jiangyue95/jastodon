package com.yue.jastodon.federation.inbox;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class ActivityObjectTest {

    private static final JsonMapper JSON_MAPPER = JsonMapper.builder().build();
    private static final URI ALICE = URI.create("https://remote.test/users/alice");

    @Test
    void readsAReference() {
        ActivityObject object = JSON_MAPPER.readValue(
                "\"https://jastodon.test/users/yue\"",
                ActivityObject.class);

        assertThat(object).isEqualTo(new ActivityObject(
                URI.create("https://jastodon.test/users/yue"),
                null,
                null,
                null));
    }

    @Test
    void readsAnEmbeddedObject() {
        ActivityObject object = JSON_MAPPER.readValue("""
                {
                  "id": "https://remote.test/users/alice#follows/1",
                  "type": "Follow",
                  "actor": "https://remote.test/users/alice",
                  "object": "https://jastodon.test/users/yue",
                  "unknown": true
                }
                """, ActivityObject.class);

        assertThat(object).isEqualTo(new ActivityObject(
                URI.create("https://remote.test/users/alice#follows/1"),
                "Follow",
                URI.create("https://remote.test/users/alice"),
                URI.create("https://jastodon.test/users/yue")));
    }

    @Test
    void readsTheFieldsOfANote() {
        ActivityObject note = read("""
                {
                  "id": "https://remote.test/users/alice/statuses/1",
                  "type": "Note",
                  "attributedTo": "https://remote.test/users/alice",
                  "content": "<p>Hello</p>",
                  "summary": "Spoilers",
                  "published": "2026-10-07T10:00:00Z",
                  "to": ["https://www.w3.org/ns/activitystreams#Public"],
                  "cc": ["https://remote.test/users/alice/followers"],
                  "url": "https://remote.test/@alice/1",
                  "inReplyTo": null
                }
                """);

        assertThat(note.content()).isEqualTo("<p>Hello</p>");
        assertThat(note.summary()).isEqualTo("Spoilers");
        assertThat(note.published()).isEqualTo("2026-10-07T10:00:00Z");
    }

    @ParameterizedTest(name="[{index}] {0}")
    @ValueSource(strings = {
            "{\"to\": [\"https://www.w3.org/ns/activitystreams#Public\"]}",
            "{\"to\": \"https://www.w3.org/ns/activitystreams#Public\"}",
            "{\"cc\": [\"https://remote.test/users/alice/followers\", " +
                    "\"https://www.w3.org/ns/activitystreams#Public\"]}",
            "{\"to\": [\"as:Public\"]}",
            "{\"to\": [\"Public\"]}",
            "{\"to\": [{\"id\": \"https://www.w3.org/ns/activitystreams#Public\"}]}",
    })
    void isPublicWhenAddressedToThePublicCollection(String json) {
        assertThat(read(json).isPublic()).isTrue();
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @ValueSource(strings = {
            "{}",
            "{\"to\": null}",
            "{\"to\": [\"https://remote.test/users/alice/followers\"], \"cc\": [\"https://remote.test/uses/bob\"]}",
            "{\"to\": [\"https://www.w3.org/ns/activitystreams#public\"]}",
            "{\"to\": [42]}",
    })
    void isNotPublicOtherwise(String json) {
        assertThat(read(json).isPublic()).isFalse();
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @ValueSource(strings = {
            "{}",
            "{\"attributedTo\": null}",
            "{\"attributedTo\": []}",
            "{\"attributedTo\": \"https://remote.test/users/alice\"}",
            "{\"attributedTo\": {\"type\": \"Person\", \"id\": \"https://remote.test/users/alice\"}}",
            "{\"attributedTo\": [\"https://remote.test/users/alice\"]}",
    })
    void isNotAttributedToAnotherActorWhenItNamesTheActorOrNoOne(String json) {
        assertThat(read(json).isAttributedToOtherThan(ALICE)).isFalse();
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @ValueSource(strings = {
            "{\"attributedTo\": \"https://remote.test/users/bob\"}",
            "{\"attributedTo\": {\"id\": \"https://remote.test/users/bob\"}}",
            "{\"attributedTo\": [\"https://remote.test/users/alice\", \"https://remote.test/users/bob\"]}",
            "{\"attributedTo\": 42}",
            "{\"attributedTo\": {\"type\": \"Person\"}}",
    })
    void isAttributedToAnotherActorWhenItNamesSomeoneElseOrCannotBeRead(String json) {
        assertThat(read(json).isAttributedToOtherThan(ALICE)).isTrue();
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @ValueSource(strings = {
            "{\"url\": \"https://remote.test/@alice/1\"}",
            "{\"url\": {\"type\": \"Link\", \"href\": \"https://remote.test/@alice/1\"}}",
            "{\"url\": [\"https://remote.test/@alice/1\", \"https://remote.test/other\"]}",
            "{\"url\": [{\"type\": \"Link\", \"href\": \"https://remote.test/@alice/1\"}]}",
    })
    void readsTheUrl(String json) {
        assertThat(read(json).urlHref()).isEqualTo(URI.create("https://remote.test/@alice/1"));
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @ValueSource(strings = {
            "{}",
            "{\"url\": null}",
            "{\"url\": 42}",
            "{\"url\": []}",
            "{\"url\": \"not a url\"}",
            "{\"url\": {\"type\": \"Link\"}}",
    })
    void hasNoUrlWhenItCannotBeRead(String json) {
        assertThat(read(json).urlHref()).isNull();
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @ValueSource(strings ={
            "{\"inReplyTo\": \"https://remote.test/users/bob/statuses/9\"}",
            "{\"inReplyTo\": {\"id\": \"https://remote.test/users/bob/statuses/9\"}}",
    })
    void isAReplyWhenItNamesAParent(String json) {
        assertThat(read(json).isReply()).isTrue();
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @ValueSource(strings = {
            "{}",
            "{\"inReplyTo\": null}",
            "{\"inReplyTo\": \"\"}",
    })
    void isNotAReplyWithoutAParent(String json) {
        assertThat(read(json).isReply()).isFalse();
    }

    @Test
    void readsAPublishedTime() {
        assertThat(read("{\"published\": \"2026-10-07T10:00:00Z\"}").publishedInstant())
                .isEqualTo(Instant.parse("2026-10-07T10:00:00Z"));
    }

    @Test
    void convertsAPublishedTimeWithAnOffsetToUtc() {
        assertThat(read("{\"published\": \"2026-10-07T10:00:00+01:00\"}").publishedInstant())
                .isEqualTo(Instant.parse("2026-10-07T09:00:00Z"));
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @ValueSource(strings = {
            "{}",
            "{\"published\": null}",
            "{\"published\": \"\"}",
            "{\"published\": \"2026-10-07T10:00:00\"}",
            "{\"published\": \"yesterday\"}",
            "{\"published\": \"2026-13-07T10:00:00Z\"}",
    })
    void hasNoPublishedTimeWhenItCannotBeRead(String json) {
        assertThat(read(json).publishedInstant()).isNull();
    }

    private static ActivityObject read(String json) {
        return JSON_MAPPER.readValue(json, ActivityObject.class);
    }
}

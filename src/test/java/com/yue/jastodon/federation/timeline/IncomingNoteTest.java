package com.yue.jastodon.federation.timeline;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.URI;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IncomingNoteTest {

    private static final URI NOTE_URI = URI.create("https://mastodon.example/users/alice/statuses/1");

    @Test
    void acceptsANoteWithoutOptionalFields() {
        IncomingNote note = new IncomingNote(NOTE_URI, null, null, "<p>Hello</p>",
                null);

        assertThat(note.uri()).isEqualTo(NOTE_URI);
        assertThat(note.untrustedHtml()).isEqualTo("<p>Hello</p>");
    }

    @Test
    void rejectsAMissingUri() {
        assertThatThrownBy(() -> new IncomingNote(null, null, null, "<p>Hello</p>",
                null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Incoming note uri must not be null");
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @NullAndEmptySource
    @ValueSource(strings = {" ", "\n"})
    void rejectsBlankHtml(String untrustedHtml) {
        assertThatThrownBy(() -> new IncomingNote(NOTE_URI, null, null, untrustedHtml, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Incoming note HTML must not be blank");
    }
}

package com.yue.jastodon.federation;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.ByteArrayResource;

import java.net.URI;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FederationPropertiesTest {

    private final FederationProperties properties = new FederationProperties(
            "yue",
            URI.create("https://jastodon.test"),
            new ByteArrayResource(new byte[0]));

    @Test
    void noteIdIsUnderTheActorsStatuses() {
        UUID id = UUID.fromString("0e1f6a3c-5b2d-4c8e-9a7f-1d2e3c4b5a69");

        assertThat(properties.noteId(id)).isEqualTo(
                URI.create("https://jastodon.test/users/yue/statuses/0e1f6a3c-5b2d-4c8e-9a7f-1d2e3c4b5a69"));
    }

    @Test
    void noteIdRejectsNull() {
        assertThatThrownBy(() -> properties.noteId(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Note id must not be null");
    }

    @Test
    void acctIsTheUsernameAtTheHost() {
        assertThat(properties.acct()).isEqualTo("yue@jastodon.test");
    }

    @Test
    void noteUuidReadsTheIdOfMyNoteUrl() {
        String url = "https://jastodon.test/users/yue/statuses/0e1f6a3c-5b2d-4c8e-9a7f-1d2e3c4b5a69";
        UUID id = UUID.fromString("0e1f6a3c-5b2d-4c8e-9a7f-1d2e3c4b5a69");

        assertThat(properties.noteUuid(URI.create(url))).contains(id);
    }

    @Test
    void noteUuidIsTheInverseOfNoteId() {
        UUID id = UUID.fromString("5d3c8b1e-7a42-4f9e-b6d0-2e8a1c4f9b73");

        URI url = properties.noteId(id);

        assertThat(properties.noteUuid(url)).contains(id);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "https://jastodon.test/users/alice/statuses/0e1f6a3c-5b2d-4c8e-9a7f-1d2e3c4b5a69",
            "https://remote.test/users/yue/statuses/0e1f6a3c-5b2d-4c8e-9a7f-1d2e3c4b5a69",
            "https://jastodon.test/users/bob/statuses/0e1f6a3c-5b2d-4c8e-9a7f-1d2e3c4b5a69",
            "https://attacker.test/users/yue/statuses/0e1f6a3c-5b2d-4c8e-9a7f-1d2e3c4b5a69",
            "http://jastodon.test/users/yue/statuses/0e1f6a3c-5b2d-4c8e-9a7f-1d2e3c4b5a69",
            "https://jastodon.test/users/yue/statuses/0E1F6A3C-5B2D-4C8E-9A7F-1D2E3C4B5A69",
            "https://jastodon.test/users/yue/statuses/1-1-1-1-1",
            "https://jastodon.test/users/yue/statuses/not-a-uuid",
            "https://jastodon.test/users/yue/statuses/",
            "https://jastodon.test/users/yue/statuses/0e1f6a3c-5b2d-4c8e-9a7f-1d2e3c4b5a69/activity",
            "https://jastodon.test/users/yue/statuses/0e1f6a3c-5b2d-4c8e-9a7f-1d2e3c4b5a69?x=1",
            "https://jastodon.test/users/yue/statuses/0e1f6a3c-5b2d-4c8e-9a7f-1d2e3c4b5a69#x",
            "https://jastodon.test/users/yue"
    })
    void noteUuidRejectsAUrlThatIsNotMyNote(String url) {
        assertThat(properties.noteUuid(URI.create(url))).isEmpty();
    }

    @Test
    void noteUuidRejectsNull() {
        assertThatThrownBy(() -> properties.noteUuid(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Note URI must not be null");
    }
}

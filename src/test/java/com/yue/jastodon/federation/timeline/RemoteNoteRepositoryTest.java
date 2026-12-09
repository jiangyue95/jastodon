package com.yue.jastodon.federation.timeline;

import com.yue.jastodon.AbstractIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.net.URI;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
class RemoteNoteRepositoryTest extends AbstractIntegrationTest {

    private static final URI ALICE = URI.create("https://mastodon.example/users/alice");
    private static final URI BOB = URI.create("https://mastodon.example/users/bob");
    private static final URI CAROL = URI.create("https://mastodon.example/users/carol");
    private static final URI NOTE_URI = URI.create("https://mastodon.example/users/alice/statuses/1");
    private static final URI NOTE_URL = URI.create("https://mastodon.example/@alice/1");
    private static final URI OTHER_NOTE_URI = URI.create("https://mastodon.example/users/alice/statuses/2");
    private static final UUID ID = UUID.fromString("5b3c1f0e-8a2d-4c6b-9e7f-1a2b3c4d5e6f");
    private static final UUID OTHER_ID = UUID.fromString("7d9e2a4b-6c8f-4e1a-b3d5-9f0e1c2b3a4d");
    private static final Instant FETCHED = Instant.parse("2026-10-07T09:00:00Z");
    private static final Instant PUBLISHED = Instant.parse("2026-10-07T10:00:00Z");
    private static final Instant RECEIVED = Instant.parse("2026-10-07T10:00:05Z");
    private static final Instant LATER = Instant.parse("2026-10-07T11:00:00Z");

    @Autowired
    RemoteNoteRepository remoteNoteRepository;

    @Autowired
    JdbcClient jdbcClient;

    long aliceId;

    @BeforeEach
    void setUp() {
        jdbcClient.sql("DELETE FROM tombstones").update();
        jdbcClient.sql("DELETE FROM remote_notes").update();
        jdbcClient.sql("DELETE FROM follows").update();
        jdbcClient.sql("DELETE FROM remote_accounts").update();
        aliceId = jdbcClient.sql("""
                                 INSERT INTO remote_accounts (actor_id, acct, inbox, fetched_at)
                                 VALUES (:actorId, 'alice@mastodon.example', 'https://mastodon.example/users/alice/inbox', :fetchedAt)
                                 RETURNING id
                                 """)
                .param("actorId", ALICE.toString())
                .param("fetchedAt", FETCHED.atOffset(ZoneOffset.UTC))
                .query(Long.class)
                .single();
    }

    @Test
    void savesAndFindsANote() {
        RemoteNote note = new RemoteNote(
                ID,
                aliceId,
                NOTE_URI,
                NOTE_URL,
                "Spoilers",
                "<p>Hello <b>world</b></p>",
                PUBLISHED,
                RECEIVED);

        assertThat(remoteNoteRepository.save(note)).isTrue();
        assertThat(remoteNoteRepository.findByUri(NOTE_URI)).contains(note);
    }

    @Test
    void keepsANoteWithoutUrlOrSummary() {
        RemoteNote note = new RemoteNote(
                ID,
                aliceId,
                NOTE_URI,
                null,
                null,
                "<p>Hellow</p>",
                PUBLISHED,
                RECEIVED);

        assertThat(remoteNoteRepository.save(note)).isTrue();
        assertThat(remoteNoteRepository.findByUri(NOTE_URI)).contains(note);
    }

    @Test
    void keepsTheFirstNoteForTheSameUri() {
        RemoteNote first = aliceNote(ID, NOTE_URI);
        remoteNoteRepository.save(first);
        RemoteNote redelivered = new RemoteNote(
                OTHER_ID,
                aliceId,
                NOTE_URI,
                null,
                null,
                "<p>Changed</p>",
                LATER,
                LATER);

        assertThat(remoteNoteRepository.save(redelivered)).isFalse();
        assertThat(remoteNoteRepository.findByUri(NOTE_URI)).contains(first);
    }

    @Test
    void findsNothingForAnUnknownUri() {
        remoteNoteRepository.save(aliceNote(ID, NOTE_URI));

        assertThat(remoteNoteRepository.findByUri(OTHER_NOTE_URI)).isEmpty();
    }

    @Test
    void rejectsANoteForAnUnknownAccount() {
        RemoteNote note = new RemoteNote(
                ID,
                aliceId + 1000,
                NOTE_URI,
                null,
                null,
                "<p>Hello</p>",
                PUBLISHED,
                RECEIVED);

        assertThatThrownBy(() -> remoteNoteRepository.save(note))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("remote_notes_remote_account_id_fkey");
    }

    @Test
    void rejectsADuplicateId() {
        remoteNoteRepository.save(aliceNote(ID, NOTE_URI));

        assertThatThrownBy(() -> remoteNoteRepository.save(aliceNote(ID, OTHER_NOTE_URI)))
                .isInstanceOf(DuplicateKeyException.class)
                .hasMessageContaining("remote_notes_pkey");
    }

    @Test
    void indexesNotesForTimelinePagingAndByAccount() {
        assertThat(jdbcClient.sql("""
                                  SELECT indexdef FROM pg_indexes
                                  WHERE tablename = 'remote_notes'
                                    AND indexname IN ('remote_notes_published_id_idx',
                                                      'remote_notes_remote_account_id_idx')
                                  ORDER BY indexname
                                  """)
                .query(String.class)
                .list())
                .containsExactly(
                        "CREATE INDEX remote_notes_published_id_idx ON public.remote_notes "
                                + "USING btree (published DESC, id DESC)",
                        "CREATE INDEX remote_notes_remote_account_id_idx ON public.remote_notes "
                                + "USING btree (remote_account_id)");
    }

    @Test
    void deletesANoteOfItsAuthor() {
        remoteNoteRepository.save(aliceNote(ID, NOTE_URI));

        assertThat(remoteNoteRepository.delete(ALICE, NOTE_URI)).isTrue();
        assertThat(remoteNoteRepository.findByUri(NOTE_URI)).isEmpty();
    }

    @Test
    void keepsANoteWhenAnotherAccountOnTheSameServerDeletesIt() {
        remoteNoteRepository.save(aliceNote(ID, NOTE_URI));
        insertAccount(BOB, "bob@mastodon.example");

        assertThat(remoteNoteRepository.delete(BOB, NOTE_URI)).isFalse();
        assertThat(remoteNoteRepository.findByUri(NOTE_URI)).isPresent();
    }

    @Test
    void deletesNothingForAnUnknownActor() {
        remoteNoteRepository.save(aliceNote(ID, NOTE_URI));

        assertThat(remoteNoteRepository.delete(CAROL, NOTE_URI)).isFalse();
        assertThat(remoteNoteRepository.findByUri(NOTE_URI)).isPresent();
    }

    @Test
    void deletesOnlyTheGivenNote() {
        remoteNoteRepository.save(aliceNote(ID, NOTE_URI));
        RemoteNote other = aliceNote(OTHER_ID, OTHER_NOTE_URI);
        remoteNoteRepository.save(other);

        assertThat(remoteNoteRepository.delete(ALICE, NOTE_URI)).isTrue();
        assertThat(remoteNoteRepository.findByUri(OTHER_NOTE_URI)).contains(other);
    }

    @Test
    void deletesANoteOnlyOnce() {
        remoteNoteRepository.save(aliceNote(ID, NOTE_URI));

        assertThat(remoteNoteRepository.delete(ALICE, NOTE_URI)).isTrue();
        assertThat(remoteNoteRepository.delete(ALICE, NOTE_URI)).isFalse();
    }

    private RemoteNote aliceNote(UUID id, URI uri) {
        return new RemoteNote(id, aliceId, uri, null, null, "<p>Hello</p>", PUBLISHED,
                RECEIVED);
    }

    private void insertAccount(URI actorId, String acct) {
        jdbcClient.sql("""
                       INSERT INTO remote_accounts (actor_id, acct, inbox, fetched_at)
                       VALUES (:actorId, :acct, :inbox, :fetchedAt)
                       """)
                .param("actorId", actorId.toString())
                .param("acct", acct)
                .param("inbox", actorId + "/inbox")
                .param("fetchedAt", FETCHED.atOffset(ZoneOffset.UTC))
                .update();
    }
}

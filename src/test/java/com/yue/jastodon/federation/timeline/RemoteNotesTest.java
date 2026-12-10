package com.yue.jastodon.federation.timeline;

import com.yue.jastodon.AbstractIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
class RemoteNotesTest extends AbstractIntegrationTest {

    private static final URI ALICE = URI.create("https://mastodon.example/users/alice");
    private static final URI BOB = URI.create("https://mastodon.example/users/bob");
    private static final URI BOB_INBOX = URI.create("https://mastodon.example.com/users/bob/inbox");
    private static final URI NOTE_URI = URI.create("https://mastodon.example/users/alice/statuses/1");
    private static final URI NOTE_URL = URI.create("https://mastodon.example/@alice/1");
    private static final String HTML = "<p>Hello <b>world</b></p>";
    private static final UUID ID = UUID.fromString("5b3c1f0e-8a2d-4c6b-9e7f-1a2b3c4d5e6f");
    private static final UUID OTHER_ID = UUID.fromString("7d9e2a4b-6c8f-4e1a-b3d5-9f0e1c2b3a4d");
    private static final Instant FETCHED = Instant.parse("2026-10-07T09:00:00Z");
    private static final Instant PUBLISHED = Instant.parse("2026-10-07T10:00:00Z");
    private static final Clock CLOCK =
            Clock.fixed(Instant.parse("2026-10-07T10:00:05.123456789Z"), ZoneOffset.UTC);
    private static final Instant RECEIVED = Instant.parse("2026-10-07T10:00:05.123456Z");

    @Autowired
    RemoteNoteRepository remoteNoteRepository;

    @Autowired
    TombstoneRepository tombstoneRepository;

    @Autowired
    TransactionTemplate transactionTemplate;

    @Autowired
    JdbcClient  jdbcClient;

    long aliceId;

    RemoteNotes remoteNotes;

    @BeforeEach
    void setUp() {
        jdbcClient.sql("DELETE FROM tombstones").update();
        jdbcClient.sql("DELETE FROM remote_notes").update();
        jdbcClient.sql("DELETE FROM follows").update();
        jdbcClient.sql("DELETE FROM remote_accounts").update();
        aliceId = jdbcClient.sql("""
                                 INSERT INTO remote_accounts (actor_id, acct, inbox, fetched_at)
                                 VALUES (:actorId, 'alice@mastodon.example',
                                         'https://mastodon.example/users/alice/inbox', :fetchedAt)
                                 RETURNING id
                                 """)
                .param("actorId", ALICE.toString())
                .param("fetchedAt", FETCHED.atOffset(ZoneOffset.UTC))
                .query(Long.class)
                .single();
        remoteNotes = new RemoteNotes(remoteNoteRepository, tombstoneRepository, List.of(ID, OTHER_ID).iterator()::next,
                CLOCK, transactionTemplate);
    }

    @Test
    void storesTheNote() {
        assertThat(remoteNotes.receive(aliceId, incoming(NOTE_URL, "Spoilers", PUBLISHED))).isEqualTo(ReceiveResult.STORED);

        assertThat(remoteNoteRepository.findByUri(NOTE_URI)).contains(stored(NOTE_URL, "Spoilers", PUBLISHED));
    }

    @Test
    void keepsAPublishedTimeExactlyOneHourAhead() {
        Instant oneHourAhead = Instant.parse("2026-10-07T11:00:05.123456Z");

        assertThat(remoteNotes.receive(aliceId, incoming(NOTE_URL, null, oneHourAhead))).isEqualTo(ReceiveResult.STORED);

        assertThat(remoteNoteRepository.findByUri(NOTE_URI)).contains(stored(NOTE_URL, null, oneHourAhead));
    }

    @Test
    void replacesAPublishedTimeMoreThanOneHourAhead() {
        Instant tooFarAhead = Instant.parse("2026-10-07T11:00:05.123457Z");

        assertThat(remoteNotes.receive(aliceId, incoming(NOTE_URL, null, tooFarAhead))).isEqualTo(ReceiveResult.STORED);

        assertThat(remoteNoteRepository.findByUri(NOTE_URI)).contains(stored(NOTE_URL, null, RECEIVED));
    }

    @Test
    void usesTheReceiveTimeWithoutAPublishedTime() {
        assertThat(remoteNotes.receive(aliceId, incoming(NOTE_URL, null, null))).isEqualTo(ReceiveResult.STORED);

        assertThat(remoteNoteRepository.findByUri(NOTE_URI)).contains(stored(NOTE_URL, null, RECEIVED));
    }

    @Test
    void truncatesThePublishedTimeToMicroseconds() {
        Instant withNanoseconds = Instant.parse("2026-10-07T11:00:05.123456789Z");

        assertThat(remoteNotes.receive(aliceId, incoming(NOTE_URL, null, withNanoseconds))).isEqualTo(ReceiveResult.STORED);

        assertThat(remoteNoteRepository.findByUri(NOTE_URI))
                .contains(stored(NOTE_URL, null, Instant.parse("2026-10-07T11:00:05.123456Z")));
    }

    @Test
    void keepsAnHttpsUrlOnTheSameHostInAnyLetterCase() {
        URI url = URI.create("HTTPS://Mastodon.Example/@alice/1");

        assertThat(remoteNotes.receive(aliceId, incoming(url, null, PUBLISHED))).isEqualTo(ReceiveResult.STORED);

        assertThat(remoteNoteRepository.findByUri(NOTE_URI)).contains(stored(url, null, PUBLISHED));
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @ValueSource(strings = {
            "http://mastodon.example/@alice/1",
            "https://evil.example/@alice/1",
            "https://mastodon.example@evil.example/@alice/1",
            "/@alice/1",
    })
    void dropsAUrlThatIsNotHttpsOnTheSameHost(String url) {
        assertThat(remoteNotes.receive(aliceId, incoming(URI.create(url), null, PUBLISHED))).isEqualTo(ReceiveResult.STORED);

        assertThat(remoteNoteRepository.findByUri(NOTE_URI)).contains(stored(null, null, PUBLISHED));
    }

    @ParameterizedTest(name = "[{index}] \"{0}\"")
    @NullAndEmptySource
    @ValueSource(strings = {" "})
    void storesABlankSummaryAsNoSummary(String summary) {
        assertThat(remoteNotes.receive(aliceId, incoming(NOTE_URL, summary, PUBLISHED))).isEqualTo(ReceiveResult.STORED);

        assertThat(remoteNoteRepository.findByUri(NOTE_URI)).contains(stored(NOTE_URL, null, PUBLISHED));
    }

    @Test
    void keepsTheFirstCopyOfARedeliveredNote() {
        assertThat(remoteNotes.receive(aliceId, incoming(NOTE_URL, "Spoilers", PUBLISHED))).isEqualTo(ReceiveResult.STORED);

        IncomingNote redelivered = new IncomingNote(NOTE_URI, null, null, "<p>Changed</p>",
                null);
        assertThat(remoteNotes.receive(aliceId, redelivered)).isEqualTo(ReceiveResult.ALREADY_STORED);

        assertThat(remoteNoteRepository.findByUri(NOTE_URI)).contains(stored(NOTE_URL, "Spoilers", PUBLISHED));
    }

    @Test
    void storesNothingForANoteItsAuthorAlreadyDeleted() {
        remoteNotes.delete(ALICE, NOTE_URI);

        assertThat(remoteNotes.receive(aliceId, incoming(NOTE_URL, null, PUBLISHED)))
                .isEqualTo(ReceiveResult.DELETED);

        assertThat(remoteNoteRepository.findByUri(NOTE_URI)).isEmpty();
    }

    @Test
    void ignoresATombstoneLeftByAnotherAuthor() {
        long bobId = jdbcClient.sql("""
                                    INSERT INTO remote_accounts (actor_id, acct, inbox, fetched_at)
                                    VALUES (:actorId, 'bob@mastodon.example', :inbox, :fetchedAt)
                                    RETURNING id
                                    """)
                .param("actorId", BOB.toString())
                .param("inbox", BOB_INBOX.toString())
                .param("fetchedAt", FETCHED.atOffset(ZoneOffset.UTC))
                .query(Long.class)
                .single();
        tombstoneRepository.save(bobId, NOTE_URI, FETCHED);

        assertThat(remoteNotes.receive(aliceId, incoming(NOTE_URL, null, PUBLISHED)))
                .isEqualTo(ReceiveResult.STORED);
    }

    @Test
    void waitsForADeleteInProgressAndThenStoresNothing() throws Exception {
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<?> delete = executor.submit(() -> transactionTemplate.executeWithoutResult(status -> {
                remoteNoteRepository.lockAuthor(ALICE);
                tombstoneRepository.save(aliceId, NOTE_URI, FETCHED);
                locked.countDown();
                awaitLatch(release);
            }));
            awaitLatch(locked);

            Future<ReceiveResult> receive = executor.submit(() -> remoteNotes.receive(aliceId, incoming(NOTE_URL,
                    null, PUBLISHED)));

            assertThatThrownBy(() -> receive.get(500, TimeUnit.MILLISECONDS))
                    .isInstanceOf(TimeoutException.class);

            release.countDown();
            delete.get(10, TimeUnit.SECONDS);
            assertThat(receive.get(10, TimeUnit.SECONDS)).isEqualTo(ReceiveResult.DELETED);
            assertThat(remoteNoteRepository.findByUri(NOTE_URI)).isEmpty();
        } finally {
            release.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void deleteRemovesTheNoteAndRecordsATombstone() {
        remoteNotes.receive(aliceId, incoming(NOTE_URL, null, PUBLISHED));

        remoteNotes.delete(ALICE, NOTE_URI);

        assertThat(remoteNoteRepository.findByUri(NOTE_URI)).isEmpty();
        assertThat(tombstoneRepository.exists(aliceId, NOTE_URI)).isTrue();
    }

    @Test
    void deleteOfANoteNotYetStoredRecordsATombstone() {
        remoteNotes.delete(ALICE, NOTE_URI);

        assertThat(tombstoneRepository.exists(aliceId, NOTE_URI)).isTrue();
    }

    @Test
    void deleteRecordsATombstoneForAHostInAnyLetterCase() {
        URI uri = URI.create("https://Mastodon.Example/users/alice/statuses/1");

        remoteNotes.delete(ALICE, uri);

        assertThat(tombstoneRepository.exists(aliceId, uri)).isTrue();
    }

    @Test
    void deleteOfANoteOnAnotherHostRecordsNoTombstone() {
        remoteNotes.delete(ALICE, URI.create("https://evil.example/users/alice/statuses/1"));

        assertThat(tombstoneCount()).isZero();
    }

    @Test
    void deleteOfTheActorItselfRecordsNoTombstone() {
        remoteNotes.delete(ALICE, ALICE);

        assertThat(tombstoneCount()).isZero();
    }

    @Test
    void deleteFromAnUnknownActorRecordsNothing() {
        remoteNotes.delete(BOB, URI.create("https://mastodon.example/users/bob/statuses/1"));

        assertThat(tombstoneCount()).isZero();
    }

    private static IncomingNote incoming(URI url, String summary, Instant published) {
        return new IncomingNote(NOTE_URI, url, summary, HTML, published);
    }

    private RemoteNote stored(URI url, String summary, Instant published) {
        return new RemoteNote(ID, aliceId, NOTE_URI, url, summary, HTML, published, RECEIVED);
    }

    private long tombstoneCount() {
        return jdbcClient.sql("SELECT COUNT(*) FROM tombstones").query(Long.class).single();
    }

    private static void awaitLatch(CountDownLatch latch) {
        try {
            if (!latch.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Timed out waiting for another thread");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}

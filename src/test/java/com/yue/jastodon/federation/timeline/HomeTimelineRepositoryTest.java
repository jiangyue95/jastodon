package com.yue.jastodon.federation.timeline;

import com.yue.jastodon.AbstractIntegrationTest;
import com.yue.jastodon.federation.note.NoteCursor;
import com.yue.jastodon.federation.timeline.HomeTimelineEntry.LocalEntry;
import com.yue.jastodon.federation.timeline.HomeTimelineEntry.RemoteEntry;
import com.yue.jastodon.federation.timeline.HomeTimelineEntry.RemoteEntry.Author;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.net.URI;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class HomeTimelineRepositoryTest extends AbstractIntegrationTest {

    private static final URI ALICE = URI.create("https://mastodon.example/users/alice");
    private static final URI ALICE_AVATAR = URI.create("https://files.mastodon.example/avatars/alice.png");
    private static final URI ALICE_NOTE = URI.create("https://mastodon.example/users/alice/statuses/1");
    private static final URI ALICE_NOTE_URL = URI.create("https://mastodon.example/@alice/1");
    private static final URI OTHER_ALICE_NOTE = URI.create("https://mastodon.example/users/alice/statuses/2");
    private static final URI BOB = URI.create("https://mastodon.example/users/bob");
    private static final URI BOB_NOTE = URI.create("https://mastodon.example/users/bob/statuses/1");
    private static final UUID LOCAL_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID OTHER_LOCAL_ID = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID REMOTE_ID = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final UUID OTHER_REMOTE_ID = UUID.fromString("44444444-4444-4444-8444-444444444444");
    private static final UUID HIGH_LOCAL_ID = UUID.fromString("9eeeeeee-eeee-4eee-8eee-eeeeeeeeeeee");
    private static final UUID MISSING_ID = UUID.fromString("55555555-5555-4555-8555-555555555555");
    private static final Instant FETCHED = Instant.parse("2026-10-07T09:00:00Z");
    private static final Instant T10 = Instant.parse("2026-10-07T10:00:00Z");
    private static final Instant T11 = Instant.parse("2026-10-07T11:00:00Z");
    private static final Instant T12 = Instant.parse("2026-10-07T12:00:00Z");
    private static final Instant T13 = Instant.parse("2026-10-07T13:00:00Z");

    @Autowired
    HomeTimelineRepository homeTimelineRepository;

    @Autowired
    RemoteNoteRepository remoteNoteRepository;

    @Autowired
    JdbcClient jdbcClient;

    long aliceId;

    @BeforeEach
    void setUp() {
        jdbcClient.sql("DELETE FROM likes").update();
        jdbcClient.sql("DELETE FROM notes").update();
        jdbcClient.sql("DELETE FROM tombstones").update();
        jdbcClient.sql("DELETE FROM remote_notes").update();
        jdbcClient.sql("DELETE FROM follows").update();
        jdbcClient.sql("DELETE FROM remote_accounts").update();
        aliceId = insertAccount(ALICE, "alice@mastodon.example", "Alice", ALICE_AVATAR);
        follow(aliceId, "ACCEPTED");
    }

    @Test
    void firstPageMergesOwnAndRemoteNotesNewestFirst() {
        saveLocal(LOCAL_ID, "older", T10);
        saveRemote(REMOTE_ID, aliceId, ALICE_NOTE, T11);
        saveLocal(OTHER_LOCAL_ID, "newer", T12);

        assertThat(homeTimelineRepository.findFirstPage(20))
                .extracting(HomeTimelineEntry::id)
                .containsExactly(OTHER_LOCAL_ID, REMOTE_ID, LOCAL_ID);
    }

    @Test
    void firstPageHoldsAtMostTheLimitAcrossBothSources() {
        saveLocal(LOCAL_ID, "first", T10);
        saveRemote(REMOTE_ID, aliceId, ALICE_NOTE, T11);
        saveLocal(OTHER_LOCAL_ID, "third", T12);
        saveRemote(OTHER_REMOTE_ID, aliceId, OTHER_ALICE_NOTE, T13);

        assertThat(homeTimelineRepository.findFirstPage(3))
                .extracting(HomeTimelineEntry::id)
                .containsExactly(OTHER_REMOTE_ID, OTHER_LOCAL_ID, REMOTE_ID);
    }

    @Test
    void firstPageOrdersNotesOfTheSameInstantByIdDescendingAcrossSources() {
        saveRemote(REMOTE_ID, aliceId, ALICE_NOTE, T10);
        saveLocal(HIGH_LOCAL_ID, "same instant", T10);

        assertThat(homeTimelineRepository.findFirstPage(20))
                .extracting(HomeTimelineEntry::id)
                .containsExactly(HIGH_LOCAL_ID, REMOTE_ID);
    }

    @Test
    void firstPageLeavesOutNotesOfAccountsThatAreNotFollowed() {
        long bobId = insertAccount(BOB, "bob@mastodon.example", null, null);
        saveRemote(REMOTE_ID, aliceId, ALICE_NOTE, T10);
        saveRemote(OTHER_REMOTE_ID, bobId, BOB_NOTE, T11);

        assertThat(homeTimelineRepository.findFirstPage(20))
                .extracting(HomeTimelineEntry::id)
                .containsExactly(REMOTE_ID);
    }

    @Test
    void firstPageLeavesOutNotesOfPendingFollows() {
        long bobId = insertAccount(BOB, "bob@mastodon.example", null, null);
        follow(bobId, "PENDING");
        saveRemote(REMOTE_ID, aliceId, ALICE_NOTE, T10);
        saveRemote(OTHER_REMOTE_ID, bobId, BOB_NOTE, T11);

        assertThat(homeTimelineRepository.findFirstPage(20))
                .extracting(HomeTimelineEntry::id)
                .containsExactly(REMOTE_ID);
    }

    @Test
    void firstPageCarriesEveryFieldOfBothKinds() {
        remoteNoteRepository.save(new RemoteNote(
                REMOTE_ID,
                aliceId,
                ALICE_NOTE,
                ALICE_NOTE_URL,
                "Spoilers",
                "<p>Hello <b>world</b></p>",
                T11,
                T11.plusSeconds(5)));
        saveLocal(LOCAL_ID, "a < b\nc", T10);

        assertThat(homeTimelineRepository.findFirstPage(20)).containsExactly(
                new RemoteEntry(
                        REMOTE_ID,
                        ALICE_NOTE,
                        ALICE_NOTE_URL,
                        "Spoilers",
                        "<p>Hello <b>world</b></p>",
                        T11,
                        new Author("alice@mastodon.example", "Alice", ALICE_AVATAR)),
                new LocalEntry(LOCAL_ID, "a < b\nc", T10));
    }

    @Test
    void firstPageKeepsMissingOptionalFieldsAsNull() {
        long bobId = insertAccount(BOB, "bob@mastodon.example", null, null);
        follow(bobId, "ACCEPTED");
        saveRemote(OTHER_REMOTE_ID, bobId, BOB_NOTE, T10);

        assertThat(homeTimelineRepository.findFirstPage(20)).containsExactly(
                new RemoteEntry(
                        OTHER_REMOTE_ID,
                        BOB_NOTE,
                        null,
                        null,
                        "<p>Hello</p>",
                        T10,
                        new Author("bob@mastodon.example", null, null)));
    }

    @Test
    void firstPageIsEmptyWithoutNotes() {
        assertThat(homeTimelineRepository.findFirstPage(20)).isEmpty();
    }

    @Test
    void pageAfterACursorHoldsTheOlderNotesOfBothSources() {
        saveLocal(LOCAL_ID, "first", T10);
        saveRemote(REMOTE_ID, aliceId, ALICE_NOTE, T11);
        saveLocal(OTHER_LOCAL_ID, "third", T12);
        saveRemote(OTHER_REMOTE_ID, aliceId, OTHER_ALICE_NOTE, T13);

        assertThat(homeTimelineRepository.findPageAfter(new NoteCursor(T12, OTHER_LOCAL_ID), 12))
                .extracting(HomeTimelineEntry::id)
                .containsExactly(REMOTE_ID, LOCAL_ID);
    }

    @Test
    void pageAfterACursorHoldsAtMostTheLimit() {
        saveLocal(LOCAL_ID, "first", T10);
        saveRemote(REMOTE_ID, aliceId, ALICE_NOTE, T11);
        saveLocal(OTHER_LOCAL_ID, "third", T12);
        saveRemote(OTHER_REMOTE_ID, aliceId, OTHER_ALICE_NOTE, T13);

        assertThat(homeTimelineRepository.findPageAfter(new NoteCursor(T12, OTHER_LOCAL_ID), 1))
                .extracting(HomeTimelineEntry::id)
                .containsExactly(REMOTE_ID);
    }

    @Test
    void pageAfterACursorSplitsNotesOfTheSameInstantByIdAcrossSources() {
        saveLocal(LOCAL_ID, "low", T10);
        saveRemote(REMOTE_ID, aliceId, ALICE_NOTE, T10);
        saveLocal(HIGH_LOCAL_ID, "high", T10);

        assertThat(homeTimelineRepository.findPageAfter(new NoteCursor(T10, HIGH_LOCAL_ID), 20))
                .extracting(HomeTimelineEntry::id)
                .containsExactly(REMOTE_ID, LOCAL_ID);
    }

    @Test
    void pageAfterACursorDoesNotNeedItsNoteToExist() {
        saveLocal(LOCAL_ID, "first", T10);
        saveRemote(REMOTE_ID, aliceId, ALICE_NOTE, T11);

        assertThat(homeTimelineRepository.findPageAfter(new NoteCursor(T12, MISSING_ID), 20))
                .extracting(HomeTimelineEntry::id)
                .containsExactly(REMOTE_ID, LOCAL_ID);
    }

    private long insertAccount(URI actorId, String acct, String name, URI avatarUrl) {
        return jdbcClient.sql("""
                              INSERT INTO remote_accounts (actor_id, acct, inbox, name, avatar_url, fetched_at)
                              VALUES (:actorId, :acct, :inbox, :name, :avatarUrl, :fetchedAt)
                              RETURNING id
                              """)
                .param("actorId", actorId.toString())
                .param("acct", acct)
                .param("inbox", actorId + "/inbox")
                .param("name", name)
                .param("avatarUrl", avatarUrl == null ? null : avatarUrl.toString())
                .param("fetchedAt", FETCHED.atOffset(ZoneOffset.UTC))
                .query(Long.class)
                .single();
    }

    private void follow(long remoteAccountId, String state) {
        jdbcClient.sql("""
                       INSERT INTO follows (remote_account_id, follow_activity_id, state, requested_at)
                       VALUES (:remoteAccountId,
                               'https://jastodon.test/users/yue#follows/' || gen_random_uuid(),
                               :state,
                               :requestedAt)
                       """)
                .param("remoteAccountId", remoteAccountId)
                .param("state", state)
                .param("requestedAt", FETCHED.atOffset(ZoneOffset.UTC))
                .update();
    }

    private void saveLocal(UUID id, String content, Instant published) {
        jdbcClient.sql("INSERT INTO notes (id, content, published) VALUES (:id, :content, :published)")
                .param("id", id)
                .param("content", content)
                .param("published", published.atOffset(ZoneOffset.UTC))
                .update();
    }

    private void saveRemote(UUID id, long remoteAccountId, URI uri, Instant published) {
        remoteNoteRepository.save(new RemoteNote(
                id, remoteAccountId, uri, null, null, "<p>Hello</p>", published,
                published.plusSeconds(5)));
    }
}

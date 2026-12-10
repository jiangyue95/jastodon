package com.yue.jastodon.federation.following;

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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
class FollowRepositoryTest extends AbstractIntegrationTest {

    private static final URI ALICE = URI.create("https://mastodon.example/users/alice");
    private static final URI ALICE_INBOX = URI.create("https://mastodon.example/users/alice/inbox");
    private static final URI BOB = URI.create("https://mastodon.example/users/bob");
    private static final URI BOB_INBOX = URI.create("https://mastodon.example/users/bob/inbox");
    private static final URI FOLLOW_ID = URI.create("https://jastodon.test/activities/follow-1");
    private static final Instant FETCHED = Instant.parse("2026-10-07T09:00:00Z");
    private static final Instant REQUESTED = Instant.parse("2026-10-07T10:00:00Z");
    private static final Instant LATER_REQUESTED = Instant.parse("2026-10-07T10:01:00Z");
    private static final Instant ACCEPTED = Instant.parse("2026-10-07T10:05:00Z");
    private static final URI ALICE_AVATAR = URI.create("https://files.mastodon.example/avatars/alice.png");
    private static final URI CAROL = URI.create("https://files.mastodon.example/users/carol");
    private static final URI CAROL_INBOX = URI.create("https://files.mastodon.example/users/carol/inbox");
    private static final URI BOB_FOLLOW_ID = URI.create("https://jastodon.test/activities/follow-bob");
    private static final URI CAROL_FOLLOW_ID = URI.create("https://jastodon.test/activities/follow-carol");

    @Autowired
    FollowRepository followRepository;

    @Autowired
    RemoteAccountRepository remoteAccountRepository;

    @Autowired
    JdbcClient jdbcClient;

    long aliceId;
    long bobId;

    @BeforeEach
    void setUp() {
        jdbcClient.sql("DELETE FROM follows").update();
        jdbcClient.sql("DELETE FROM tombstones").update();
        jdbcClient.sql("DELETE FROM remote_notes").update();
        jdbcClient.sql("DELETE FROM remote_accounts").update();
        aliceId = remoteAccountRepository.save(
                ALICE, "alice@mastodon.example", ALICE_INBOX, null, null, FETCHED);
        bobId = remoteAccountRepository.save(
                BOB, "bob@mastodon.example", BOB_INBOX, null, null, FETCHED);
    }

    @Test
    void savesAndFindsAPendingRequest() {
        long id = followRepository.saveRequest(aliceId, FOLLOW_ID, REQUESTED).orElseThrow();

        assertThat(followRepository.findByRemoteAccountId(aliceId)).contains(new Follow(
                id,
                aliceId,
                FOLLOW_ID,
                FollowState.PENDING,
                REQUESTED,
                null));
    }

    @Test
    void findsNothingForAnAccountThatIsNotFollowed() {
        followRepository.saveRequest(aliceId, FOLLOW_ID, REQUESTED);

        assertThat(followRepository.findByRemoteAccountId(bobId)).isEmpty();
    }

    @Test
    void keepsTheFirstRequestForTheSameAccount() {
        long id = followRepository.saveRequest(aliceId, FOLLOW_ID, REQUESTED).orElseThrow();

        assertThat(followRepository.saveRequest(
                aliceId, URI.create("https://jastodon.test/activities/follow-2"), LATER_REQUESTED)).isEmpty();
        assertThat(followRepository.findByRemoteAccountId(aliceId)).contains(new Follow(
                id,
                aliceId,
                FOLLOW_ID,
                FollowState.PENDING,
                REQUESTED,
                null));
    }

    @Test
    void rejectsADuplicateFollowActivityId() {
        followRepository.saveRequest(aliceId, FOLLOW_ID, REQUESTED);

        assertThatThrownBy(() -> followRepository.saveRequest(
                bobId, FOLLOW_ID, REQUESTED))
                .isInstanceOf(DuplicateKeyException.class)
                .hasMessageContaining("follows_follow_activity_id_key");
    }

    @Test
    void rejectsARequestForAnUnknownAccount() {
        assertThatThrownBy(() -> followRepository.saveRequest(
                bobId + 1000, URI.create("https://jastodon.test/activities/follow-2"), REQUESTED))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("follows_remote_account_id_fkey");
    }

    @Test
    void keepsAnAccountThatIsFollowed() {
        followRepository.saveRequest(aliceId, FOLLOW_ID, REQUESTED);

        assertThatThrownBy(() -> jdbcClient.sql("DELETE FROM remote_accounts WHERE id = :id")
                    .param("id", aliceId)
                    .update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("follows_remote_account_id_fkey");
        assertThat(remoteAccountRepository.findByActorId(ALICE)).isPresent();
    }

    @Test
    void readsAnAcceptedFollow() {
        long followRowId = jdbcClient.sql("""
                        INSERT INTO follows (remote_account_id, follow_activity_id, state, requested_at, accepted_at)
                        VALUES (:remoteAccountId, :followActivityId, :state, :requestedAt, :acceptedAt)
                        RETURNING id
                        """)
                .param("remoteAccountId", aliceId)
                .param("followActivityId", FOLLOW_ID.toString())
                .param("state", FollowState.ACCEPTED.name())
                .param("requestedAt", REQUESTED.atOffset(ZoneOffset.UTC))
                .param("acceptedAt", ACCEPTED.atOffset(ZoneOffset.UTC))
                .query(Long.class)
                .single();

        assertThat(followRepository.findByRemoteAccountId(aliceId))
                .contains(new Follow(
                        followRowId,
                        aliceId,
                        FOLLOW_ID,
                        FollowState.ACCEPTED,
                        REQUESTED,
                        ACCEPTED));
    }

    @Test
    void removesAndReturnsAPendingFollow() {
        long id = followRepository.saveRequest(aliceId, FOLLOW_ID, REQUESTED).orElseThrow();

        assertThat(followRepository.removeByRemoteAccountId(aliceId)).contains(new Follow(
                id,
                aliceId,
                FOLLOW_ID,
                FollowState.PENDING,
                REQUESTED,
                null));
        assertThat(followRepository.findByRemoteAccountId(aliceId)).isEmpty();
    }

    @Test
    void removesAndReturnsAnAcceptedFollow() {
        long id = followRepository.saveRequest(aliceId, FOLLOW_ID, REQUESTED).orElseThrow();
        followRepository.markAccepted(ALICE, FOLLOW_ID, ACCEPTED);

        assertThat(followRepository.removeByRemoteAccountId(aliceId)).contains(new Follow(
                id,
                aliceId,
                FOLLOW_ID,
                FollowState.ACCEPTED,
                REQUESTED,
                ACCEPTED));
        assertThat(followRepository.findByRemoteAccountId(aliceId)).isEmpty();
    }

    @Test
    void removesNothingForAnAccountThatIsNotFollowed() {
        long id = followRepository.saveRequest(aliceId, FOLLOW_ID, REQUESTED).orElseThrow();

        assertThat(followRepository.removeByRemoteAccountId(bobId)).isEmpty();
        assertThat(followRepository.findByRemoteAccountId(aliceId)).contains(new Follow(
                id,
                aliceId,
                FOLLOW_ID,
                FollowState.PENDING,
                REQUESTED,
                null));
    }

    @Test
    void removesAFollowOnlyOnce() {
        followRepository.saveRequest(aliceId, FOLLOW_ID, REQUESTED);
        assertThat(followRepository.removeByRemoteAccountId(aliceId)).isPresent();
        assertThat(followRepository.removeByRemoteAccountId(aliceId)).isEmpty();
    }

    @Test
    void firstPageListsTheNewestFollowFirstWithItsAccount() {
        remoteAccountRepository.save(ALICE, "alice@mastodon.example", ALICE_INBOX, "Alice", ALICE_AVATAR, FETCHED);
        long aliceFollowId = followRepository.saveRequest(aliceId, FOLLOW_ID, LATER_REQUESTED).orElseThrow();
        long bobFollowId = followRepository.saveRequest(bobId, BOB_FOLLOW_ID, REQUESTED).orElseThrow();
        followRepository.markAccepted(BOB, BOB_FOLLOW_ID, ACCEPTED);

        assertThat(followRepository.findFirstPage(10)).containsExactly(
                new FollowedAccount(bobFollowId, FollowState.ACCEPTED, bob()),
                new FollowedAccount(aliceFollowId, FollowState.PENDING, new RemoteAccount(
                        aliceId,
                        ALICE,
                        "alice@mastodon.example",
                        ALICE_INBOX,
                        "Alice",
                        ALICE_AVATAR,
                        FETCHED)));
    }

    @Test
    void firstPageHoldsAtMostTheLimit() {
        followRepository.saveRequest(aliceId, FOLLOW_ID, REQUESTED);
        long bobFollowId = followRepository.saveRequest(bobId, BOB_FOLLOW_ID, REQUESTED).orElseThrow();

        assertThat(followRepository.findFirstPage(1)).containsExactly(
                new FollowedAccount(bobFollowId, FollowState.PENDING, bob()));
    }

    @Test
    void pageAfterACursorHoldsTheOlderFollows() {
        long aliceFollowId = followRepository.saveRequest(aliceId, FOLLOW_ID, REQUESTED).orElseThrow();
        long bobFollowId = followRepository.saveRequest(bobId, BOB_FOLLOW_ID, REQUESTED).orElseThrow();

        assertThat(followRepository.findPageAfter(bobFollowId, 10)).containsExactly(
                new FollowedAccount(aliceFollowId, FollowState.PENDING, alice()));
    }

    @Test
    void pageAfterACursorHoldsAtMostTheLimit() {
        long carolId = remoteAccountRepository.save(
                CAROL, "carol@mastodon.example", CAROL_INBOX, null, null, FETCHED);
        followRepository.saveRequest(aliceId, FOLLOW_ID, REQUESTED);
        long bobFollowId = followRepository.saveRequest(bobId, BOB_FOLLOW_ID, REQUESTED).orElseThrow();
        long carolFollowId = followRepository.saveRequest(carolId, CAROL_FOLLOW_ID, REQUESTED).orElseThrow();

        assertThat(followRepository.findPageAfter(carolFollowId, 1)).containsExactly(new FollowedAccount(bobFollowId, FollowState.PENDING, bob()));
    }

    @Test
    void pageAfterACursorDoesNotNeedItsFollowToExist() {
        long aliceFollowId = followRepository.saveRequest(aliceId, FOLLOW_ID, REQUESTED).orElseThrow();
        long bobFollowId = followRepository.saveRequest(bobId, BOB_FOLLOW_ID, REQUESTED).orElseThrow();
        followRepository.removeByRemoteAccountId(bobId);

        assertThat(followRepository.findPageAfter(bobFollowId, 10)).containsExactly(
                new FollowedAccount(aliceFollowId, FollowState.PENDING, alice()));
    }

    private RemoteAccount alice() {
        return new RemoteAccount(
                aliceId, ALICE, "alice@mastodon.example", ALICE_INBOX, null, null, FETCHED);
    }

    private RemoteAccount bob() {
        return new RemoteAccount(
                bobId, BOB, "bob@mastodon.example", BOB_INBOX, null, null, FETCHED);
    }
}

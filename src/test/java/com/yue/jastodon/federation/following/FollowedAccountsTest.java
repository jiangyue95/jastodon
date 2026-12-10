package com.yue.jastodon.federation.following;

import com.yue.jastodon.AbstractIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.net.URI;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
class FollowedAccountsTest extends AbstractIntegrationTest {

    private static final URI ALICE = URI.create("https://mastodon.example/users/alice");
    private static final URI ALICE_INBOX = URI.create("https://mastodon.example/users/alice/inbox");
    private static final URI ALICE_FOLLOW_ID =
            URI.create("https://jastodon.test/users/yue#follows/2ba78572-9429-4cd3-ab4a-bd82f9a5659b");
    private static final URI BOB = URI.create("https://mastodon.example/users/bob");
    private static final URI BOB_INBOX = URI.create("https://mastodon.example/users/bob/inbox");
    private static final URI BOB_FOLLOW_ID =
            URI.create("https://jastodon.test/users/yue#follows/75362f45-fe45-473f-9114-abfc7cc43513");
    private static final URI CAROL = URI.create("https://mastodon.example/users/carol");
    private static final Instant FETCHED = Instant.parse("2026-10-07T09:00:00Z");
    private static final Instant REQUESTED = Instant.parse("2026-10-07T10:00:00Z");
    private static final Instant ACCEPTED = Instant.parse("2026-10-07T10:30:00Z");

    @Autowired
    RemoteAccountRepository remoteAccountRepository;

    @Autowired
    FollowRepository followRepository;

    @Autowired
    JdbcClient jdbcClient;

    long aliceId;
    long bobId;

    FollowedAccounts followedAccounts;

    @BeforeEach
    void setUp() {
        jdbcClient.sql("DELETE FROM follows").update();
        jdbcClient.sql("DELETE FROM tombstones").update();
        jdbcClient.sql("DELETE FROM remote_notes").update();
        jdbcClient.sql("DELETE FROM remote_accounts").update();
        aliceId = remoteAccountRepository.save(ALICE, "alice@mastodon.example", ALICE_INBOX, null,
                null, FETCHED);
        bobId = remoteAccountRepository.save(BOB, "bob@mastodon.example", BOB_INBOX, null, null,
                FETCHED);
        followedAccounts = new FollowedAccounts(followRepository);
    }

    @Test
    void findsTheAccountOfAnAcceptedFollow() {
        followRepository.saveRequest(aliceId, ALICE_FOLLOW_ID, REQUESTED);
        followRepository.markAccepted(ALICE, ALICE_FOLLOW_ID, ACCEPTED);

        assertThat(followedAccounts.acceptedAccountId(ALICE)).contains(aliceId);
    }

    @Test
    void findsTheRightAccountAmongSeveralAcceptedFollows() {
        followRepository.saveRequest(aliceId, ALICE_FOLLOW_ID, REQUESTED);
        followRepository.markAccepted(ALICE, ALICE_FOLLOW_ID, ACCEPTED);
        followRepository.saveRequest(bobId, BOB_FOLLOW_ID, REQUESTED);
        followRepository.markAccepted(BOB, BOB_FOLLOW_ID, ACCEPTED);

        assertThat(followedAccounts.acceptedAccountId(BOB)).contains(bobId);
    }

    @Test
    void findsNothingForAPendingFollow() {
        followRepository.saveRequest(aliceId, ALICE_FOLLOW_ID, REQUESTED);

        assertThat(followedAccounts.acceptedAccountId(ALICE)).isEmpty();
    }

    @Test
    void findsNothingForAnAccountThatIsNotFollowed() {
        followRepository.saveRequest(bobId, BOB_FOLLOW_ID, REQUESTED);
        followRepository.markAccepted(BOB, BOB_FOLLOW_ID, ACCEPTED);

        assertThat(followedAccounts.acceptedAccountId(ALICE)).isEmpty();
    }

    @Test
    void findsNothingForAnUnknownActor() {
        followRepository.saveRequest(aliceId, ALICE_FOLLOW_ID, REQUESTED);
        followRepository.markAccepted(ALICE, ALICE_FOLLOW_ID, ACCEPTED);

        assertThat(followedAccounts.acceptedAccountId(CAROL)).isEmpty();
    }
}

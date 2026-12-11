package com.yue.jastodon.federation.following;

import com.yue.jastodon.AbstractIntegrationTest;
import com.yue.jastodon.federation.remote.RemoteActor;
import com.yue.jastodon.federation.remote.RemoteActorFetcher;
import com.yue.jastodon.federation.remote.RemoteFetchException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@SpringBootTest
class RemoteAccountsTest extends AbstractIntegrationTest {

    private static final Clock CLOCK =
            Clock.fixed(Instant.parse("2026-10-07T10:00:00.123456789Z"), ZoneOffset.UTC);
    private static final URI ALICE = URI.create("https://mastodon.example/users/alice");
    private static final URI ALICE_INBOX = URI.create("https://mastodon.example/users/alice/inbox");
    private static final URI ALICE_AVATAR = URI.create("https://files.mastodon.example/avatars/alice.png");
    private static final URI NEW_INBOX = URI.create("https://mastodon.example/inbox");
    private static final URI NEW_AVATAR = URI.create("https://files.mastodon.example/avatars/alice-2.png");
    private static final Instant EARLIER_FETCH = Instant.parse("2026-10-06T09:00:00Z");

    @Autowired
    RemoteAccountRepository remoteAccountRepository;

    @Autowired
    JdbcClient  jdbcClient;

    private final RemoteActorFetcher remoteActorFetcher = mock(RemoteActorFetcher.class);

    RemoteAccounts remoteAccounts;

    @BeforeEach
    void setUp() {
        jdbcClient.sql("DELETE FROM follows").update();
        jdbcClient.sql("DELETE FROM tombstones").update();
        jdbcClient.sql("DELETE FROM remote_notes").update();
        jdbcClient.sql("DELETE FROM remote_accounts").update();
        remoteAccounts = new RemoteAccounts(remoteAccountRepository, remoteActorFetcher, CLOCK);
    }

    @Test
    void refreshesAKnownAccountFromItsActorDocument() {
        long id = remoteAccountRepository.save(
                ALICE, "alice@mastodon.example", ALICE_INBOX, "Alice", ALICE_AVATAR, EARLIER_FETCH);
        when(remoteActorFetcher.fetch(ALICE))
                .thenReturn(new RemoteActor(ALICE, NEW_INBOX, "Alice B.", NEW_AVATAR));

        assertThat(remoteAccounts.refresh(ALICE)).isTrue();

        assertThat(remoteAccountRepository.findByActorId(ALICE)).contains(new RemoteAccount(
                id,
                ALICE,
                "alice@mastodon.example",
                NEW_INBOX,
                "Alice B.",
                NEW_AVATAR,
                Instant.parse("2026-10-07T10:00:00.123456Z")));
    }

    @Test
    void fetchesNothingForAnUnknownAccount() {
        assertThat(remoteAccounts.refresh(ALICE)).isFalse();

        verifyNoInteractions(remoteActorFetcher);
        assertThat(remoteAccountRepository.findByActorId(ALICE)).isEmpty();
    }

    @Test
    void keepsTheAccountWhenItsActorCannotBeFetched() {
        long id = remoteAccountRepository.save(
                ALICE, "alice@mastodon.example", ALICE_INBOX, "Alice", ALICE_AVATAR, EARLIER_FETCH);
        RemoteFetchException failure = new RemoteFetchException("Cannot fetch " + ALICE);
        when(remoteActorFetcher.fetch(ALICE)).thenThrow(failure);

        assertThatThrownBy(() -> remoteAccounts.refresh(ALICE)).isSameAs(failure);

        assertThat(remoteAccountRepository.findByActorId(ALICE)).contains(new RemoteAccount(
                id, ALICE, "alice@mastodon.example", ALICE_INBOX, "Alice", ALICE_AVATAR, EARLIER_FETCH));
    }
}

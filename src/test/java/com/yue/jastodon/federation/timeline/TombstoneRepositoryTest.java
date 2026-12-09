package com.yue.jastodon.federation.timeline;

import com.yue.jastodon.AbstractIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.net.URI;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
class TombstoneRepositoryTest extends AbstractIntegrationTest {

    private static final URI ALICE = URI.create("https://mastodon.example/users/alice");
    private static final URI BOB = URI.create("https://mastodon.example/users/bob");
    private static final URI NOTE_URI = URI.create("https://mastodon.example/users/alice/statuses/1");
    private static final URI OTHER_NOTE_URI = URI.create("https://mastodon.example/users/alice/statuses/2");
    private static final Instant FETCHED = Instant.parse("2026-10-07T09:00:00Z");
    private static final Instant DELETED = Instant.parse("2026-10-07T10:00:00Z");
    private static final Instant LATER = Instant.parse("2026-10-07T11:00:00Z");

    @Autowired
    TombstoneRepository tombstoneRepository;

    @Autowired
    JdbcClient jdbcClient;

    long aliceId;
    long bobId;

    @BeforeEach
    void setUp() {
        jdbcClient.sql("DELETE FROM tombstones").update();
        jdbcClient.sql("DELETE FROM remote_notes").update();
        jdbcClient.sql("DELETE FROM follows").update();
        jdbcClient.sql("DELETE FROM remote_accounts").update();
        aliceId = insertAccount(ALICE, "alice@mastodon.example");
        bobId = insertAccount(BOB, "bob@mastodon.example");
    }

    @Test
    void savesATombstone() {
        assertThat(tombstoneRepository.save(aliceId, NOTE_URI, DELETED)).isTrue();

        assertThat(tombstoneRepository.exists(aliceId, NOTE_URI)).isTrue();
    }

    @Test
    void findsNoTombstoneForAnotherUri() {
        tombstoneRepository.save(aliceId, NOTE_URI, DELETED);

        assertThat(tombstoneRepository.exists(aliceId, NOTE_URI)).isTrue();
        assertThat(tombstoneRepository.exists(aliceId, OTHER_NOTE_URI)).isFalse();
    }

    @Test
    void findsNoTombstoneOfAnotherAuthor() {
        tombstoneRepository.save(aliceId, NOTE_URI, DELETED);

        assertThat(tombstoneRepository.exists(aliceId, NOTE_URI)).isTrue();
        assertThat(tombstoneRepository.exists(bobId, NOTE_URI)).isFalse();
    }

    @Test
    void keepsTheFirstTombstoneForTheSameNote() {
        assertThat(tombstoneRepository.save(aliceId, NOTE_URI, DELETED)).isTrue();
        assertThat(tombstoneRepository.save(aliceId, NOTE_URI, LATER)).isFalse();

        Instant createdAt = jdbcClient.sql("SELECT created_at FROM tombstones WHERE uri = :uri")
                .param("uri", NOTE_URI.toString())
                .query((rs, rowNum) -> rs.getObject("created_at",
                        OffsetDateTime.class).toInstant())
                .single();
        assertThat(createdAt).isEqualTo(DELETED);
    }

    @Test
    void rejectsATombstoneForAnUnknownAccount() {
        assertThatThrownBy(() -> tombstoneRepository.save(aliceId + bobId + 1000, NOTE_URI, DELETED))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("tombstones_remote_account_id_fkey");
    }

    private long insertAccount(URI actorId, String acct) {
        return jdbcClient.sql("""
                              INSERT INTO remote_accounts (actor_id, acct, inbox, fetched_at)
                              VALUES (:actorId, :acct, :inbox, :fetchedAt)
                              RETURNING id
                              """)
                .param("actorId", actorId.toString())
                .param("acct", acct)
                .param("inbox", actorId + "/inbox")
                .param("fetchedAt", FETCHED.atOffset(ZoneOffset.UTC))
                .query(Long.class)
                .single();
    }
}

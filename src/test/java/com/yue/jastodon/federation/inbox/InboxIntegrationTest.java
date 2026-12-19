package com.yue.jastodon.federation.inbox;

import com.yue.jastodon.AbstractIntegrationTest;
import com.yue.jastodon.TestKeys;
import com.yue.jastodon.federation.FederationProperties;
import com.yue.jastodon.federation.actor.ActorKeys;
import com.yue.jastodon.federation.follower.Follower;
import com.yue.jastodon.federation.follower.FollowerRepository;
import com.yue.jastodon.federation.remote.RemoteActor;
import com.yue.jastodon.federation.remote.RemoteActorFetcher;
import com.yue.jastodon.federation.remote.RemoteActorKeyFetcher;
import com.yue.jastodon.federation.remote.RemoteFetchException;
import com.yue.jastodon.federation.remote.RemoteKey;
import com.yue.jastodon.federation.signature.HttpSignatureSigner;
import com.yue.jastodon.federation.signature.SignatureHeaders;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.client.RestTestClient;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@ExtendWith(OutputCaptureExtension.class)
class InboxIntegrationTest extends AbstractIntegrationTest {

    private static final String INBOX = "/users/yue/inbox";
    private static final URI REMOTE_ACTOR = URI.create("https://remote.test/users/alice");
    private static final URI REMOTE_KEY_ID = URI.create("https://remote.test/users/alice#main-key");
    private static final KeyPair REMOTE_KEY_PAIR = TestKeys.generateRsaKeyPair();
    private static final URI OUR_FOLLOW_ID =
            URI.create("https://jastodon.test/users/yue#follows/5f1d7a3e-2b8c-4e6f-9a01-3c4d5e6f7a8b");
    private static final String MY_NOTE_ID = "7c0e4a52-3f1d-4b8e-9a6c-2d5f8e1b0a93";

    @Autowired
    RestTestClient client;

    @Autowired
    JdbcClient jdbcClient;

    @Autowired
    FollowerRepository followerRepository;

    @LocalServerPort
    int port;

    @MockitoBean
    RemoteActorKeyFetcher keyFetcher;

    @MockitoBean
    RemoteActorFetcher remoteActorFetcher;

    @BeforeEach
    void remoteKeyIsKnown() {
        jdbcClient.sql("DELETE FROM likes").update();
        jdbcClient.sql("DELETE FROM notes").update();
        jdbcClient.sql("DELETE FROM followers").update();
        jdbcClient.sql("DELETE FROM follows").update();
        jdbcClient.sql("DELETE FROM tombstones").update();
        jdbcClient.sql("DELETE FROM remote_notes").update();
        jdbcClient.sql("DELETE FROM remote_accounts").update();
        when(keyFetcher.fetch(REMOTE_KEY_ID))
                .thenReturn(new RemoteKey(REMOTE_KEY_ID, REMOTE_ACTOR, REMOTE_KEY_PAIR.getPublic()));
        when(remoteActorFetcher.fetch(REMOTE_ACTOR))
                .thenReturn(new RemoteActor(
                        REMOTE_ACTOR,
                        URI.create("https://remote.test/users/alice/inbox"),
                        null,
                        null));
    }

    @Test
    void acceptsCorrectlySignedActivity() {
        byte[] body = followJson().getBytes(StandardCharsets.UTF_8);

        postSigned(body).expectStatus().isAccepted();
    }

    @Test
    void rejectsUnsignedActivity() {
        client.post().uri(INBOX)
                .contentType(MediaType.parseMediaType("application/activity+json"))
                .body("{\"type\":\"Follow\"}")
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void rejectsTamperedBody() {
        byte[] signedBody = followJson().getBytes(StandardCharsets.UTF_8);
        byte[] tamperedBody = followJson().replace("\"Follow\"", "\"Delete\"")
                .getBytes(StandardCharsets.UTF_8);

        postSigned(remoteSigner(), signedBody, tamperedBody).expectStatus().isUnauthorized();
    }

    @Test
    void logsWhyAnActivityWasRejected(CapturedOutput output) {
        byte[] signedBody = followJson().getBytes(StandardCharsets.UTF_8);
        byte[] tamperedBody = followJson().replace("\"Follow\"", "\"Delete\"")
                .getBytes(StandardCharsets.UTF_8);

        postSigned(remoteSigner(), signedBody, tamperedBody).expectStatus().isUnauthorized();

        assertThat(output).contains("Digest does not match the body");
        assertThat(output).doesNotContain("\"Delete\"");
        assertThat(output).doesNotContain("keyId=\"");
    }

    @Test
    void rejectsWhenKeyCannotBeFetched() {
        when(keyFetcher.fetch(REMOTE_KEY_ID)).thenThrow(new RemoteFetchException("unreachable"));
        byte[] body = followJson().getBytes(StandardCharsets.UTF_8);

        postSigned(body).expectStatus().isUnauthorized();
    }

    @Test
    void rejectsActivityFromAnotherActor() {
        byte[] body = """
                {
                  "id": "https://remote.test/activities/follow-2",
                  "type": "Follow",
                  "actor": "https://remote.test/users/bob",
                  "object": "https://jastodon.test/users/yue"
                }
                """.getBytes(StandardCharsets.UTF_8);

        postSigned(body).expectStatus().isUnauthorized();
    }

    @Test
    void rejectsMalformedJson(CapturedOutput output) {
        byte[] body = "not json".getBytes(StandardCharsets.UTF_8);

        postSigned(body).expectStatus().isBadRequest();

        assertThat(output).contains("Inbox answered 400: Cannot parse activity");
    }

    @Test
    void rejectsActivityWithoutActor(CapturedOutput output) {
        byte[] body = """
                {
                  "id": "https://remote.test/activities/follow-3",
                  "type": "Follow",
                  "object": "https://jastodon.test/users/yue"
                }
                """.getBytes(StandardCharsets.UTF_8);

        postSigned(body).expectStatus().isBadRequest();

        assertThat(output).contains("Inbox answered 400: Activity has no actor");
    }

    @Test
    void rejectsFollowWithoutId() {
        byte[] bodyWithoutId = """
                {
                  "type": "Follow",
                  "actor": "https://remote.test/users/alice",
                  "object": "https://jastodon.test/users/yue"
                }
                """.getBytes(StandardCharsets.UTF_8);

        postSigned(bodyWithoutId).expectStatus().isBadRequest();

        assertThat(followerRepository.findAll()).isEmpty();
    }

    @Test
    void rejectsSignatureMadeWithAnotherKey() {
        KeyPair attacker = TestKeys.generateRsaKeyPair();
        FederationProperties forged = new FederationProperties(
                "alice",
                URI.create("https://remote.test"),
                new ByteArrayResource(TestKeys.toPem(attacker.getPrivate()).getBytes(StandardCharsets.UTF_8)));
        HttpSignatureSigner attackerSigner = new HttpSignatureSigner(new ActorKeys(forged), forged, Clock.systemUTC());
        byte[] body = followJson().getBytes(StandardCharsets.UTF_8);

        postSigned(attackerSigner, body, body).expectStatus().isUnauthorized();
    }

    @Test
    void signedFollowStoresTheFollower() {
        byte[] body = followJson().getBytes(StandardCharsets.UTF_8);

        postSigned(body).expectStatus().isAccepted();

        List<Follower> followers = followerRepository.findAll();
        assertThat(followers).hasSize(1);
        Follower follower = followers.get(0);
        assertThat(follower.actorId()).isEqualTo(REMOTE_ACTOR);
        assertThat(follower.inbox()).isEqualTo(URI.create("https://remote.test/users/alice/inbox"));

        assertThat(follower.followActivityId()).isEqualTo(URI.create("https://remote.test/activities/follow-1"));
    }

    @Test
    void answers503WhenTheFollowerCannotBeFetched(CapturedOutput output) {
        when(remoteActorFetcher.fetch(REMOTE_ACTOR)).thenThrow(new RemoteFetchException("Unreachable"));
        byte[] body = followJson().getBytes(StandardCharsets.UTF_8);

        postSigned(body).expectStatus().isEqualTo(503);

        assertThat(followerRepository.findAll()).isEmpty();
        assertThat(output).contains("Inbox answered 503: Cannot fetch actor https://remote.test/users/alice");
    }

    @Test
    void signedUndoRemovesTheFollower() {
        followerRepository.save(new Follower(
                REMOTE_ACTOR,
                URI.create("https://remote.test/users/alice/inbox"),
                URI.create("https://remote.test/activities/follow-1"),
                Instant.parse("2026-10-07T10:00:00Z")));

        byte[] body = """
                {
                  "@context": "https://www.w3.org/ns/activitystreams",
                  "id": "https://remote.test/activities/undo-1",
                  "type": "Undo",
                  "actor": "https://remote.test/users/alice",
                  "object": {
                    "id": "https://remote.test/activities/follow-1",
                    "type": "Follow",
                    "actor": "https://remote.test/users/alice",
                    "object": "https://jastodon.test/users/yue"
                  }
                }
                """.getBytes(StandardCharsets.UTF_8);

        postSigned(body).expectStatus().isAccepted();

        assertThat(followerRepository.findAll()).isEmpty();
    }

    @Test
    void rejectsUndoWithoutObject(CapturedOutput output) {
        byte[] body = """
                {
                  "id": "https://remote.test/activities/undo-1",
                  "type": "Undo",
                  "actor": "https://remote.test/users/alice"
                }
                """.getBytes(StandardCharsets.UTF_8);

        postSigned(body).expectStatus().isBadRequest();

        assertThat(output).contains("Inbox answered 400: Undo has no object id");
    }

    @Test
    void signedAcceptMarksTheFollowAccepted() {
        long aliceId = insertAlice();
        insertPendingFollow(aliceId);
        byte[] body = """
                {
                  "@context": "https://www.w3.org/ns/activitystreams",
                  "id": "https://remote.test/users/alice#accepts/follows/1",
                  "type": "Accept",
                  "actor": "https://remote.test/users/alice",
                  "object": {
                    "id": "%s",
                    "type": "Follow",
                    "actor": "https://jastodon.test/users/yue",
                    "object": "https://remote.test/users/alice"
                  }
                }
                """.formatted(OUR_FOLLOW_ID).getBytes(StandardCharsets.UTF_8);

        postSigned(body).expectStatus().isAccepted();
        String state = jdbcClient.sql("SELECT state FROM follows WHERE follow_activity_id = :id")
                .param("id", OUR_FOLLOW_ID.toString())
                .query(String.class)
                .single();
        assertThat(state).isEqualTo("ACCEPTED");
    }

    @Test
    void signedRejectRemovesTheFollow() {
        long aliceId = insertAlice();
        insertPendingFollow(aliceId);
        byte[] body = """
                {
                  "@context": "https://www.w3.org/ns/activitystreams",
                  "id": "https://remote.test/users/alice#rejects/follows/1",
                  "type": "Reject",
                  "actor": "https://remote.test/users/alice",
                  "object": {
                    "id": "%s",
                    "type": "Follow",
                    "actor": "https://jastodon.test/users/yue",
                    "object": "https://remote.test/users/alice"
                  }
                }
                """.formatted(OUR_FOLLOW_ID).getBytes(StandardCharsets.UTF_8);

        postSigned(body).expectStatus().isAccepted();

        assertThat(jdbcClient.sql("SELECT COUNT(*) FROM follows WHERE follow_activity_id = :id")
                .param("id", OUR_FOLLOW_ID.toString())
                .query(long.class)
                .single()).isZero();
    }

    @Test
    void signedCreateStoresThePublicNoteOfAFollowedAccount() {
        long aliceId = insertAlice();
        insertAcceptedFollow(aliceId);
        byte[] body = """
                {
                  "@context": "https://www.w3.org/ns/activitystreams",
                  "id": "https://remote.test/users/alice/statuses/1/activity",
                  "type": "Create",
                  "actor": "https://remote.test/users/alice",
                  "published": "2026-10-07T09:59:59Z",
                  "to": ["https://www.w3.org/ns/activitystreams#Public"],
                  "cc": ["https://remote.test/users/alice/followers"],
                  "object": {
                    "id": "https://remote.test/users/alice/statuses/1",
                    "type": "Note",
                    "attributedTo": "https://remote.test/users/alice",
                    "content": "<p>Hello <b>world</b></p>",
                    "summary": null,
                    "published": "2026-10-07T09:59:59Z",
                    "url": "https://remote.test/@alice/1",
                    "to": ["https://www.w3.org/ns/activitystreams#Public"],
                    "cc": ["https://remote.test/users/alice/followers"],
                    "inReplyTo": null
                  }
                }
                """.getBytes(StandardCharsets.UTF_8);

        postSigned(body).expectStatus().isAccepted();

        Map<String, Object> note = jdbcClient.sql("""
                                                  SELECT remote_account_id, url, summary, untrusted_html
                                                  FROM remote_notes
                                                  WHERE uri = :uri
                                                  """)
                .param("uri", "https://remote.test/users/alice/statuses/1")
                .query()
                .singleRow();
        assertThat(note)
                .containsEntry("remote_account_id", aliceId)
                .containsEntry("url", "https://remote.test/@alice/1")
                .containsEntry("summary", null)
                .containsEntry("untrusted_html", "<p>Hello <b>world</b></p>");
        Instant published = jdbcClient.sql("SELECT published FROM remote_notes WHERE uri = :uri")
                .param("uri", "https://remote.test/users/alice/statuses/1")
                .query((rs, rowNum) -> rs.getObject("published", OffsetDateTime.class)
                        .toInstant())
                .single();
        assertThat(published).isEqualTo(Instant.parse("2026-10-07T09:59:59Z"));
    }

    @Test
    void signedDeleteRemovesTheNoteOfItsAuthor() {
        long aliceId = insertAlice();
        insertNote(aliceId);
        byte[] body = """
                {
                  "@context": "https://www.w3.org/ns/activitystreams",
                  "id": "https://remote.test/users/alice/statuses/1#delete",
                  "type": "Delete",
                  "actor": "https://remote.test/users/alice",
                  "to": ["https://www.w3.org/ns/activitystreams#Public"],
                  "object": {
                    "id": "https://remote.test/users/alice/statuses/1",
                    "type": "Tombstone",
                    "atomUri": "https://remote.test/users/alice/statuses/1"
                  }
                }
                """.getBytes(StandardCharsets.UTF_8);

        postSigned(body).expectStatus().isAccepted();

        Long remaining = jdbcClient.sql("SELECT COUNT(*) FROM remote_notes WHERE uri = :uri")
                .param("uri", "https://remote.test/users/alice/statuses/1")
                .query(Long.class)
                .single();
        assertThat(remaining).isZero();
    }

    @Test
    void signedCreateAfterItsDeleteStoresNothing(CapturedOutput output) {
        long aliceId = insertAlice();
        insertAcceptedFollow(aliceId);
        byte[] delete = """
                {
                  "@context": "https://www.w3.org/ns/activitystreams",
                  "id": "https://remote.test/users/alice/statuses/1#delete",
                  "type": "Delete",
                  "actor": "https://remote.test/users/alice",
                  "to": ["https://www.w3.org/ns/activitystreams#Public"],
                  "object": {
                    "id": "https://remote.test/users/alice/statuses/1",
                    "type": "Tombstone",
                    "atomUri": "https://remote.test/users/alice/statuses/1"
                  }
                }
                """.getBytes(StandardCharsets.UTF_8);
        byte[] create = """
                {
                  "@context": "https://www.w3.org/ns/activitystreams",
                  "id": "https://remote.test/users/alice/statuses/1/activity",
                  "type": "Create",
                  "actor": "https://remote.test/users/alice",
                  "to": ["https://www.w3.org/ns/activitystreams#Public"],
                  "object": {
                    "id": "https://remote.test/users/alice/statuses/1",
                    "type": "Note",
                    "attributedTo": "https://remote.test/users/alice",
                    "content": "<p>Hello</p>",
                    "published": "2026-10-07T09:59:59Z",
                    "to": ["https://www.w3.org/ns/activitystreams#Public"]
                  }
                }
                """.getBytes(StandardCharsets.UTF_8);

        postSigned(delete).expectStatus().isAccepted();
        postSigned(create).expectStatus().isAccepted();

        Long notes = jdbcClient.sql("SELECT COUNT(*) FROM remote_notes WHERE uri = :uri")
                .param("uri", "https://remote.test/users/alice/statuses/1")
                .query(Long.class)
                .single();
        assertThat(notes).isZero();
        Long tombstones = jdbcClient.sql("""
                                         SELECT COUNT(*) FROM tombstones
                                         WHERE uri = :uri AND remote_account_id = :remoteAccountId
                                         """)
                .param("uri", "https://remote.test/users/alice/statuses/1")
                .param("remoteAccountId", aliceId)
                .query(Long.class)
                .single();
        assertThat(tombstones).isEqualTo(1L);
        assertThat(output).contains("Create of a deleted note: actor=https://remote.test/users/alice, "
                + "note=https://remote.test/users/alice/statuses/1");
    }

    @Test
    void signedUpdateRefreshesTheAccountFromItsFetchedActor() {
        long aliceId = insertAlice();
        when(remoteActorFetcher.fetch(REMOTE_ACTOR)).thenReturn(new RemoteActor(
                REMOTE_ACTOR,
                URI.create("https://remote.test/inbox"),
                "Alice B.",
                URI.create("https://files.remote.test/avatars/alice-2.png")));

        byte[] body = """
                {
                  "@context": ["https://www.w3.org/ns/activitystreams", "https://w3id.org/security/v1"],
                  "id": "https://remote.test/users/alice#updates/1",
                  "type": "Update",
                  "actor": "https://remote.test/users/alice",
                  "to": ["https://www.w3.org/ns/activitystreams#Public"],
                  "object": {
                    "id": "https://remote.test/users/alice",
                    "type": "Person",
                    "inbox": "https://remote.test/users/alice/inbox",
                    "name": "Name in the embedded copy"
                  }
                }
                """.getBytes(StandardCharsets.UTF_8);

        postSigned(body).expectStatus().isAccepted();

        Map<String, Object> row = jdbcClient.sql("""
                                                 SELECT acct, inbox, name, avatar_url
                                                 FROM remote_accounts
                                                 WHERE id = :id
                                                 """)
                .param("id", aliceId)
                .query()
                .singleRow();

        assertThat(row).containsExactlyInAnyOrderEntriesOf(Map.of(
                "acct", "alice@remote.test",
                "inbox", "https://remote.test/inbox",
                "name", "Alice B.",
                "avatar_url", "https://files.remote.test/avatars/alice-2.png"));
        Instant fetchedAt = jdbcClient.sql("SELECT fetched_at FROM remote_accounts WHERE id = :id")
                .param("id", aliceId)
                .query((rs, rowNum) -> rs.getObject("fetched_at", OffsetDateTime.class)
                        .toInstant())
                .single();
        assertThat(fetchedAt).isAfter(Instant.parse("2026-10-07T10:00:00Z"));
    }

    @Test
    void signedLikeStoresTheLike() {
        insertMyNote();

        postSigned(likeJson().getBytes(StandardCharsets.UTF_8)).expectStatus().isAccepted();

        assertThat(countAlicesLikes()).isEqualTo(1);
    }

    @Test
    void signedUndoOfALikeRemovesIt() {
        insertMyNote();
        postSigned(likeJson().getBytes(StandardCharsets.UTF_8)).expectStatus().isAccepted();
        byte[] undo = """
                {
                  "@context": "https://www.w3.org/ns/activitystreams",
                  "id": "https://remote.test/users/alice#likes/1/undo",
                  "type": "Undo",
                  "actor": "https://remote.test/users/alice",
                  "object": {
                    "id": "https://remote.test/users/alice#likes/1",
                    "type": "Like",
                    "actor": "https://remote.test/users/alice",
                    "object": "https://jastodon.test/users/yue/statuses/7c0e4a52-3f1d-4b8e-9a6c-2d5f8e1b0a93"
                  }
                }
                """.getBytes(StandardCharsets.UTF_8);

        postSigned(undo).expectStatus().isAccepted();

        assertThat(countAlicesLikes()).isZero();
    }

    private long insertAlice() {
        return jdbcClient.sql("""
                              INSERT INTO remote_accounts (actor_id, acct, inbox, fetched_at)
                              VALUES (:actorId, :acct, :inbox, :fetchedAt)
                              RETURNING id
                              """)
                .param("actorId", REMOTE_ACTOR.toString())
                .param("acct", "alice@remote.test")
                .param("inbox", "https://remote.test/users/alice/inbox")
                .param("fetchedAt", Instant.parse("2026-10-07T10:00:00Z").atOffset(ZoneOffset.UTC))
                .query(Long.class)
                .single();
    }

    private void insertPendingFollow(long remoteAccountId) {
        jdbcClient.sql("""
                       INSERT INTO follows (remote_account_id, follow_activity_id, state, requested_at)
                       VALUES (:remoteAccountId, :followActivityId, :state, :requestedAt)
                       """)
                .param("remoteAccountId", remoteAccountId)
                .param("followActivityId", OUR_FOLLOW_ID.toString())
                .param("state", "PENDING")
                .param("requestedAt", Instant.parse("2026-10-07T10:30:00Z").atOffset(ZoneOffset.UTC))
                .update();
    }

    private void insertAcceptedFollow(long remoteAccountId) {
        jdbcClient.sql("""
                       INSERT INTO follows (remote_account_id, follow_activity_id, state, requested_at, accepted_at)
                       VALUES (:remoteAccountId, :followActivityId, :state, :requestedAt, :acceptedAt)
                       """)
                .param("remoteAccountId", remoteAccountId)
                .param("followActivityId", OUR_FOLLOW_ID.toString())
                .param("state", "ACCEPTED")
                .param("requestedAt", Instant.parse("2026-10-07T10:30:00Z").atOffset(ZoneOffset.UTC))
                .param("acceptedAt", Instant.parse("2026-10-07T10:31:00Z").atOffset(ZoneOffset.UTC))
                .update();
    }

    private void insertNote(long remoteAccountId) {
        jdbcClient.sql("""
                       INSERT INTO remote_notes (id, remote_account_id, uri, untrusted_html, published, received_at)
                       VALUES (gen_random_uuid(), :remoteAccountId, :uri, :untrustedHtml, :published, :receivedAt)
                       """)
                .param("remoteAccountId", remoteAccountId)
                .param("uri", "https://remote.test/users/alice/statuses/1")
                .param("untrustedHtml", "<p>Hello</p>")
                .param("published", Instant.parse("2026-10-07T09:59:59Z").atOffset(ZoneOffset.UTC))
                .param("receivedAt", Instant.parse("2026-10-07T10:00:01Z").atOffset(ZoneOffset.UTC))
                .update();
    }

    private void insertMyNote() {
        jdbcClient.sql("INSERT INTO notes (id, content, published) VALUES (:id, :content, :published)")
                .param("id", UUID.fromString(MY_NOTE_ID))
                .param("content", "my note")
                .param("published", Instant.parse("2026-10-07T09:00:00Z").atOffset(ZoneOffset.UTC))
                .update();
    }

    private long countAlicesLikes() {
        return jdbcClient.sql("SELECT COUNT(*) FROM likes WHERE note_id = :noteId AND actor_id = :actorId")
                .param("noteId", UUID.fromString(MY_NOTE_ID))
                .param("actorId", REMOTE_ACTOR.toString())
                .query(Long.class)
                .single();
    }

    private static String likeJson() {
        return """
                {
                  "@context": "https://www.w3.org/ns/activitystreams",
                  "id": "https://remote.test/users/alice#likes/1",
                  "type": "Like",
                  "actor": "https://remote.test/users/alice",
                  "object": "https://jastodon.test/users/yue/statuses/7c0e4a52-3f1d-4b8e-9a6c-2d5f8e1b0a93"
                }
                """;
    }

    private RestTestClient.ResponseSpec postSigned(byte[] body) {
        return postSigned(remoteSigner(), body, body);
    }

    private RestTestClient.ResponseSpec postSigned(HttpSignatureSigner signer, byte[] signedBody, byte[] sentBody) {
        SignatureHeaders headers = signer.sign(
                HttpMethod.POST, URI.create("http://localhost:" + port + INBOX), signedBody);
        return client.post().uri(INBOX)
                .header("Date", headers.date())
                .header("Digest", headers.digest())
                .header("Signature", headers.signature())
                .contentType(MediaType.parseMediaType("application/activity+json"))
                .body(sentBody)
                .exchange();
    }

    private static String followJson() {
        return """
                {
                  "id": "https://remote.test/activities/follow-1",
                  "type": "Follow",
                  "actor": "https://remote.test/users/alice",
                  "object": "https://jastodon.test/users/yue"
                }
                """;
    }

    private static HttpSignatureSigner remoteSigner() {
        FederationProperties remote = new FederationProperties(
                "alice",
                URI.create("https://remote.test"),
                new ByteArrayResource(TestKeys.toPem(REMOTE_KEY_PAIR.getPrivate()).getBytes(StandardCharsets.UTF_8)));
        return new HttpSignatureSigner(new ActorKeys(remote), remote, Clock.systemUTC());
    }
}

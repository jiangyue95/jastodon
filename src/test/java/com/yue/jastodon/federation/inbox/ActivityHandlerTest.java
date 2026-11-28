package com.yue.jastodon.federation.inbox;

import com.yue.jastodon.AbstractIntegrationTest;
import com.yue.jastodon.federation.delivery.DeliveryRepository;
import com.yue.jastodon.federation.follower.Follower;
import com.yue.jastodon.federation.follower.FollowerRepository;
import com.yue.jastodon.federation.following.FollowReplies;
import com.yue.jastodon.federation.remote.RemoteActor;
import com.yue.jastodon.federation.remote.RemoteActorFetcher;
import com.yue.jastodon.federation.remote.RemoteFetchException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@SpringBootTest
@ExtendWith(OutputCaptureExtension.class)
class ActivityHandlerTest extends AbstractIntegrationTest {

    private static final Instant NOW = Instant.parse("2026-10-07T10:00:00Z");
    private static final URI ALICE = URI.create("https://remote.test/users/alice");
    private static final URI ALICE_INBOX = URI.create("https://remote.test/users/alice/inbox");
    private static final URI FOLLOW_ID = URI.create("https://remote.test/activities/follow-1");
    private static final URI YUE = URI.create("https://jastodon.test/users/yue");
    private static final URI UNDO_ID = URI.create("https://remote.test/activities/undo-1");
    private static final Follower ALICE_FOLLOWER = new Follower(ALICE, ALICE_INBOX, FOLLOW_ID, NOW);
    private static final URI BOB = URI.create("https://remote.test/users/bob");
    private static final URI OUR_FOLLOW_ID =
            URI.create("https://jastodon.test/users/yue#follows/c8348a9b-7cfb-4781-9d7e-38bdd0cf441c");
    private static final URI ACCEPT_ID = URI.create("https://remote.test/users/alice#accepts/follows/1");
    private static final URI REJECT_ID = URI.create("https://remote.test/users/alice#rejects/follows/1");

    @Autowired
    ActivityHandler activityHandler;

    @Autowired
    JdbcClient jdbcClient;

    @Autowired
    JsonMapper jsonMapper;

    @MockitoBean
    RemoteActorFetcher remoteActorFetcher;

    @MockitoBean
    Clock clock;

    @MockitoSpyBean
    DeliveryRepository deliveryRepository;

    @MockitoSpyBean
    FollowerRepository followerRepository;

    @MockitoBean
    FollowReplies followReplies;

    @BeforeEach
    void setUp() {
        jdbcClient.sql("DELETE FROM followers").update();
        jdbcClient.sql("DELETE FROM deliveries").update();
        when(remoteActorFetcher.fetch(ALICE)).thenReturn(new RemoteActor(ALICE, ALICE_INBOX, null, null));
        when(clock.instant()).thenReturn(NOW);
    }

    @Test
    void followOfOurActorStoresTheFollower() {
        activityHandler.handle(new IncomingActivity(FOLLOW_ID, "Follow", ALICE, ActivityObject.reference(YUE)));

        assertThat(followerRepository.findAll()).containsExactly(new Follower(ALICE, ALICE_INBOX, FOLLOW_ID, NOW));
    }

    @Test
    void ignoresOtherActivityTypes() {
        activityHandler.handle(new IncomingActivity(FOLLOW_ID, "Like", ALICE, ActivityObject.reference(YUE)));

        assertThat(followerRepository.findAll()).isEmpty();
        verifyNoInteractions(remoteActorFetcher);
    }

    @Test
    void ignoresFollowOfSomeoneElse() {
        activityHandler.handle(new IncomingActivity(
                FOLLOW_ID,
                "Follow",
                ALICE,
                ActivityObject.reference(URI.create("https://jastodon.test/users/bob"))));

        assertThat(followerRepository.findAll()).isEmpty();
        verifyNoInteractions(remoteActorFetcher);
    }

    @Test
    void followIsRetriedLaterWhenTheActorCannotBeFetched() {
        when(remoteActorFetcher.fetch(ALICE)).thenThrow(new RemoteFetchException("unreachable"));

        assertThatThrownBy(() -> activityHandler.handle(new IncomingActivity(FOLLOW_ID, "Follow", ALICE, ActivityObject.reference(YUE))))
                .isInstanceOf(RetryLaterException.class);
        assertThat(followerRepository.findAll()).isEmpty();
    }

    @Test
    void rejectsFollowWithoutId() {
        assertThatThrownBy(() -> activityHandler.handle(new IncomingActivity(null, "Follow", ALICE, ActivityObject.reference(YUE))))
                .isInstanceOf(InvalidActivityException.class)
                .hasMessageContaining("Follow has no id");
        assertThat(followerRepository.findAll()).isEmpty();
        verifyNoInteractions(remoteActorFetcher);
    }

    @Test
    void rejectsFollowWithoutObject() {
        assertThatThrownBy(() -> activityHandler.handle(
                new IncomingActivity(FOLLOW_ID, "Follow", ALICE, null)))
                .isInstanceOf(InvalidActivityException.class)
                .hasMessageContaining("Follow has no object");
        assertThat(followerRepository.findAll()).isEmpty();
        verifyNoInteractions(remoteActorFetcher);
    }

    @Test
    void rejectsFollowWhoseObjectHasNoId() {
        assertThatThrownBy(() -> activityHandler.handle(new IncomingActivity(
                FOLLOW_ID,
                "Follow",
                ALICE,
                new ActivityObject(null, "Person", null, null))))
                .isInstanceOf(InvalidActivityException.class)
                .hasMessageContaining("no object id");
        assertThat(followerRepository.findAll()).isEmpty();
        verifyNoInteractions(remoteActorFetcher);
    }

    @Test
    void followEnqueuesAnAcceptToTheFollowersInbox() {
        activityHandler.handle(new IncomingActivity(FOLLOW_ID, "Follow", ALICE, ActivityObject.reference(YUE)));

        Map<String, Object> delivery = jdbcClient.sql("SELECT inbox, body FROM deliveries")
                .query()
                .singleRow();

        assertThat(delivery).containsEntry("inbox", ALICE_INBOX.toString());
        assertThat(jsonMapper.readTree((String) delivery.get("body"))).isEqualTo(jsonMapper.readTree("""
                {
                  "@context": "https://www.w3.org/ns/activitystreams",
                  "id": "https://jastodon.test/users/yue#accepts/follows/e534a88167429ce6497473a846acf3915cf9b6148afd215a9590a55078bbd9cb",
                  "type": "Accept",
                  "actor": "https://jastodon.test/users/yue",
                  "object": {
                    "id": "https://remote.test/activities/follow-1",
                    "type": "Follow",
                    "actor": "https://remote.test/users/alice",
                    "object": "https://jastodon.test/users/yue"
                  }
                }
                """));
    }

    @Test
    void followIsNotStoredWhenTheAcceptCannotBeEnqueued() {
        doThrow(new DataAccessResourceFailureException("database went away"))
                .when(deliveryRepository).enqueue(any(), any(), any());

        assertThatThrownBy(() -> activityHandler.handle(new IncomingActivity(FOLLOW_ID, "Follow", ALICE, ActivityObject.reference(YUE))))
                .isInstanceOf(DataAccessResourceFailureException.class);
        assertThat(followerRepository.findAll()).isEmpty();
    }

    @Test
    void acceptIsNotEnqueuedWhenTheFollowerCannotBeStored() {
        doThrow(new DataAccessResourceFailureException("database went away"))
                .when(followerRepository).save(any());

        assertThatThrownBy(() -> activityHandler.handle(new IncomingActivity(FOLLOW_ID, "Follow", ALICE, ActivityObject.reference(YUE))))
                .isInstanceOf(DataAccessResourceFailureException.class);
        assertThat(jdbcClient.sql("SELECT COUNT(*) FROM deliveries").query(Long.class).single()).isZero();
    }

    @Test
    void undoRemovesTheFollower(CapturedOutput output) {
        followerRepository.save(ALICE_FOLLOWER);

        activityHandler.handle(new IncomingActivity(
                UNDO_ID,
                "Undo",
                ALICE,
                new ActivityObject(FOLLOW_ID, "Follow", ALICE, YUE)));

        assertThat(followerRepository.findAll()).isEmpty();
        assertThat(output).doesNotContain("Undo matched no follower");
    }

    @Test
    void undoByLinkRemovesTheFollower() {
        followerRepository.save(ALICE_FOLLOWER);

        activityHandler.handle(new IncomingActivity(
                UNDO_ID,
                "Undo",
                ALICE,
                ActivityObject.reference(FOLLOW_ID)));

        assertThat(followerRepository.findAll()).isEmpty();
    }

    @Test
    void rejectsUndoWithoutObject() {
        followerRepository.save(ALICE_FOLLOWER);

        assertThatThrownBy(() -> activityHandler.handle(new IncomingActivity(
                UNDO_ID,
                "Undo",
                ALICE,
                null)))
                .isInstanceOf(InvalidActivityException.class)
                .hasMessageContaining("Undo has no object id");
        assertThat(followerRepository.findAll()).containsExactly(ALICE_FOLLOWER);
    }

    @Test
    void rejectsUndoWhoseObjectHasNoId() {
        followerRepository.save(ALICE_FOLLOWER);

        assertThatThrownBy(() -> activityHandler.handle(new IncomingActivity(
                UNDO_ID,
                "Undo",
                ALICE,
                new ActivityObject(null, "Follow", ALICE, YUE))))
                .isInstanceOf(InvalidActivityException.class)
                .hasMessageContaining("Undo has no object id");
        assertThat(followerRepository.findAll()).containsExactly(ALICE_FOLLOWER);
    }

    @Test
    void ignoresUndoOfOtherTypes() {
        followerRepository.save(ALICE_FOLLOWER);

        activityHandler.handle(new IncomingActivity(
                UNDO_ID,
                "Undo",
                ALICE,
                new ActivityObject(FOLLOW_ID, "Like", ALICE, YUE)));

        assertThat(followerRepository.findAll()).containsExactly(ALICE_FOLLOWER);
    }

    @Test
    void rejectsUndoOfAnotherActorsFollow() {
        followerRepository.save(ALICE_FOLLOWER);

        assertThatThrownBy(() -> activityHandler.handle(new IncomingActivity(
                UNDO_ID,
                "Undo",
                ALICE,
                new ActivityObject(FOLLOW_ID, "Follow", BOB, YUE))))
                .isInstanceOf(InvalidActivityException.class)
                .hasMessageContaining("Undone Follow actor does not match the Undo actor");
        assertThat(followerRepository.findAll()).containsExactly(ALICE_FOLLOWER);
    }

    @Test
    void rejectsUndoWhoseFollowHasNoActor() {
        followerRepository.save(ALICE_FOLLOWER);

        assertThatThrownBy(() -> activityHandler.handle(new IncomingActivity(
                UNDO_ID,
                "Undo",
                ALICE,
                new ActivityObject(FOLLOW_ID, "Follow", null, YUE))))
                .isInstanceOf(InvalidActivityException.class)
                .hasMessageContaining("Undone Follow has no actor");
        assertThat(followerRepository.findAll()).containsExactly(ALICE_FOLLOWER);
    }

    @Test
    void ignoresUndoOfAFollowOfSomeoneElse() {
        followerRepository.save(ALICE_FOLLOWER);

        activityHandler.handle(new IncomingActivity(
                UNDO_ID,
                "Undo",
                ALICE,
                new ActivityObject(FOLLOW_ID, "Follow", ALICE, URI.create("https://jastodon.test/users/bob"))));

        assertThat(followerRepository.findAll()).containsExactly(ALICE_FOLLOWER);
    }

    @Test
    void rejectsUndoWhoseFollowHasNoObject() {
        followerRepository.save(ALICE_FOLLOWER);

        assertThatThrownBy(() -> activityHandler.handle(new IncomingActivity(
                UNDO_ID,
                "Undo",
                ALICE,
                new ActivityObject(FOLLOW_ID, "Follow", ALICE, null))))
                .isInstanceOf(InvalidActivityException.class)
                .hasMessageContaining("Undone Follow has no object");
        assertThat(followerRepository.findAll()).containsExactly(ALICE_FOLLOWER);
    }

    @Test
    void logsAnUndoThatMatchesNoFollower(CapturedOutput output) {
        activityHandler.handle(new IncomingActivity(
                UNDO_ID,
                "Undo",
                ALICE,
                ActivityObject.reference(FOLLOW_ID)));

        assertThat(output).contains("Undo matched no follower: actor=https://remote.test/users/alice, follow=https://remote.test/activities/follow-1");
    }

    @Test
    void acceptOfOurFollowIsPassedOn(CapturedOutput output) {
        when(followReplies.accept(ALICE, OUR_FOLLOW_ID)).thenReturn(true);

        activityHandler.handle(new IncomingActivity(
                ACCEPT_ID,
                "Accept",
                ALICE,
                new ActivityObject(OUR_FOLLOW_ID, "Follow", YUE, ALICE)));

        verify(followReplies).accept(ALICE, OUR_FOLLOW_ID);
        assertThat(output).doesNotContain("Accept matched no follow request");
    }

    @Test
    void acceptByLinkIsPassedOn() {
        when(followReplies.accept(ALICE, OUR_FOLLOW_ID)).thenReturn(true);

        activityHandler.handle(new IncomingActivity(
                ACCEPT_ID,
                "Accept",
                ALICE,
                ActivityObject.reference(OUR_FOLLOW_ID)));

        verify(followReplies).accept(ALICE, OUR_FOLLOW_ID);
    }

    @Test
    void rejectsAcceptWithoutObject() {
        assertThatThrownBy(() -> activityHandler.handle(new IncomingActivity(
                ACCEPT_ID,
                "Accept",
                ALICE,
                null)))
                .isInstanceOf(InvalidActivityException.class)
                .hasMessageContaining("Accept has no object id");
        verifyNoInteractions(followReplies);
    }

    @Test
    void ignoresAcceptOfOtherTypes() {
        activityHandler.handle(new IncomingActivity(
                ACCEPT_ID,
                "Accept",
                ALICE,
                new ActivityObject(OUR_FOLLOW_ID, "Like", YUE, ALICE)));

        verifyNoInteractions(followReplies);
    }

    @Test
    void logsAnAcceptThatMatchesNoFollowRequest(CapturedOutput output) {
        when(followReplies.accept(ALICE, OUR_FOLLOW_ID)).thenReturn(false);

        activityHandler.handle(new IncomingActivity(
                ACCEPT_ID,
                "Accept",
                ALICE,
                new ActivityObject(OUR_FOLLOW_ID, "Follow", YUE, ALICE)));

        assertThat(output).contains("Accept matched no follow request: "
                + "actor=https://remote.test/users/alice, "
                + "follow=https://jastodon.test/users/yue#follows/c8348a9b-7cfb-4781-9d7e-38bdd0cf441c");
    }

    @Test
    void rejectOfOurFollowIsPassedOn(CapturedOutput output) {
        when(followReplies.reject(ALICE, OUR_FOLLOW_ID)).thenReturn(true);

        activityHandler.handle(new IncomingActivity(
                REJECT_ID,
                "Reject",
                ALICE,
                new ActivityObject(OUR_FOLLOW_ID, "Follow", YUE, ALICE)));

        verify(followReplies).reject(ALICE, OUR_FOLLOW_ID);
        assertThat(output).doesNotContain("Reject matched no follow request");
    }

    @Test
    void rejectByLinkIsPassedOn() {
        when(followReplies.reject(ALICE, OUR_FOLLOW_ID)).thenReturn(true);

        activityHandler.handle(new IncomingActivity(
                REJECT_ID,
                "Reject",
                ALICE,
                ActivityObject.reference(OUR_FOLLOW_ID)));

        verify(followReplies).reject(ALICE, OUR_FOLLOW_ID);
    }

    @Test
    void rejectsRejectWithoutObject() {
        assertThatThrownBy(() -> activityHandler.handle(new IncomingActivity(
                REJECT_ID,
                "Reject",
                ALICE,
                null)))
                .isInstanceOf(InvalidActivityException.class)
                .hasMessageContaining("Reject has no object id");
        verifyNoInteractions(followReplies);
    }

    @Test
    void ignoresRejectOfOtherTypes() {
        activityHandler.handle(new IncomingActivity(
                REJECT_ID,
                "Reject",
                ALICE,
                new ActivityObject(OUR_FOLLOW_ID, "Like", YUE, ALICE)));

        verifyNoInteractions(followReplies);
    }

    @Test
    void logsARejectThatMatchesNoFollowRequest(CapturedOutput output) {
        when(followReplies.reject(ALICE, OUR_FOLLOW_ID)).thenReturn(false);

        activityHandler.handle(new IncomingActivity(
                REJECT_ID,
                "Reject",
                ALICE,
                new ActivityObject(OUR_FOLLOW_ID, "Follow", YUE, ALICE)));

        assertThat(output).contains("Reject matched no follow request: "
                + "actor=https://remote.test/users/alice, "
                + "follow=https://jastodon.test/users/yue#follows/c8348a9b-7cfb-4781-9d7e-38bdd0cf441c");
    }
}

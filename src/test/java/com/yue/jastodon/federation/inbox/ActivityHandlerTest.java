package com.yue.jastodon.federation.inbox;

import com.yue.jastodon.AbstractIntegrationTest;
import com.yue.jastodon.federation.delivery.DeliveryRepository;
import com.yue.jastodon.federation.follower.Follower;
import com.yue.jastodon.federation.follower.FollowerRepository;
import com.yue.jastodon.federation.following.FollowReplies;
import com.yue.jastodon.federation.following.FollowedAccounts;
import com.yue.jastodon.federation.following.RemoteAccounts;
import com.yue.jastodon.federation.note.NoteLikes;
import com.yue.jastodon.federation.remote.RemoteActor;
import com.yue.jastodon.federation.remote.RemoteActorFetcher;
import com.yue.jastodon.federation.remote.RemoteFetchException;
import com.yue.jastodon.federation.timeline.IncomingNote;
import com.yue.jastodon.federation.timeline.ReceiveResult;
import com.yue.jastodon.federation.timeline.RemoteNotes;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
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
    private static final URI CREATE_ID = URI.create("https://remote.test/users/alice/statuses/1/activity");
    private static final URI DELETE_ID = URI.create("https://remote.test/users/alice/statuses/1#delete");
    private static final URI UPDATE_ID = URI.create("https://remote.test/users/alice#updates/1");
    private static final URI NOTE_ID = URI.create("https://remote.test/users/alice/statuses/1");
    private static final URI NOTE_URL = URI.create("https://remote.test/@alice/1");
    private static final long ALICE_ACCOUNT_ID = 42L;
    private static final URI MY_NOTE =
            URI.create("https://jastodon.test/users/yue/statuses/7c0e4a52-3f1d-4b8e-9a6c-2d5f8e1b0a93");
    private static final URI LIKE_ID = URI.create("https://remote.test/users/alice#likes/1");
    private static final URI UNDO_LIKE_ID = URI.create("https://remote.test/users/alice#likes/1/undo");
    private static final String PUBLIC_NOTE = """
            {
              "id": "https://remote.test/users/alice/statuses/1",
              "type": "Note",
              "attributedTo": "https://remote.test/users/alice",
              "content": "<p>Hello</p>",
              "summary": "Spoilers",
              "published": "2026-10-07T09:59:59Z",
              "url": "https://remote.test/@alice/1",
              "to": ["https://www.w3.org/ns/activitystreams#Public"],
              "cc": ["https://remote.test/users/alice/followers"],
              "inReplyTo": null
            }
            """;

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

    @MockitoBean
    FollowedAccounts followedAccounts;

    @MockitoBean
    RemoteNotes remoteNotes;

    @MockitoBean
    RemoteAccounts remoteAccounts;

    @MockitoBean
    NoteLikes noteLikes;

    @BeforeEach
    void setUp() {
        jdbcClient.sql("DELETE FROM followers").update();
        jdbcClient.sql("DELETE FROM deliveries").update();
        when(remoteActorFetcher.fetch(ALICE)).thenReturn(new RemoteActor(ALICE, ALICE_INBOX, null, null));
        when(clock.instant()).thenReturn(NOW);
        when(followedAccounts.acceptedAccountId(ALICE)).thenReturn(Optional.of(ALICE_ACCOUNT_ID));
        when(remoteNotes.receive(anyLong(), any())).thenReturn(ReceiveResult.STORED);
        when(remoteAccounts.refresh(ALICE)).thenReturn(true);
        when(noteLikes.unlike(any(), any())).thenReturn(true);
    }

    @Test
    void followOfOurActorStoresTheFollower() {
        activityHandler.handle(new IncomingActivity(FOLLOW_ID, "Follow", ALICE, ActivityObject.reference(YUE)));

        assertThat(followerRepository.findAll()).containsExactly(new Follower(ALICE, ALICE_INBOX, FOLLOW_ID, NOW));
    }

    @Test
    void ignoresOtherActivityTypes() {
        activityHandler.handle(new IncomingActivity(FOLLOW_ID, "Announce", ALICE, ActivityObject.reference(YUE)));

        assertThat(followerRepository.findAll()).isEmpty();
        verifyNoInteractions(remoteActorFetcher, noteLikes);
    }

    @Test
    void ignoresAnActivityWithoutAType() {
        activityHandler.handle(new IncomingActivity(FOLLOW_ID, null, ALICE, ActivityObject.reference(YUE)));

        assertThat(followerRepository.findAll()).isEmpty();
        verifyNoInteractions(remoteActorFetcher, noteLikes);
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
                new ActivityObject(FOLLOW_ID, "Announce", ALICE, YUE)));

        assertThat(followerRepository.findAll()).containsExactly(ALICE_FOLLOWER);
        verifyNoInteractions(noteLikes);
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

    @Test
    void createOfAPublicNoteFromAFollowedAccountIsStored(CapturedOutput output) {
        activityHandler.handle(create(note()));

        verify(remoteNotes).receive(ALICE_ACCOUNT_ID, new IncomingNote(
                NOTE_ID,
                NOTE_URL,
                "Spoilers",
                "<p>Hello</p>",
                Instant.parse("2026-10-07T09:59:59Z")));
        assertThat(output).doesNotContain("Create of a note that is already stored");
    }

    @Test
    void passesNoTimeForAnUnreadablePublishedTime() {
        ObjectNode note = note();
        note.put("published", "yesterday");

        activityHandler.handle(create(note));

        verify(remoteNotes).receive(ALICE_ACCOUNT_ID, new IncomingNote(NOTE_ID, NOTE_URL, "Spoilers",
                "<p>Hello</p>", null));
    }

    @Test
    void rejectsCreateWithoutObject() {
        assertThatThrownBy(() -> activityHandler.handle(new IncomingActivity(CREATE_ID, "Create", ALICE,
                null)))
                .isInstanceOf(InvalidActivityException.class)
                .hasMessage("Create has no object id");
        verifyNoInteractions(followedAccounts, remoteNotes);
    }

    @Test
    void rejectsCreateWhoseObjectHasNoId() {
        ObjectNode note = note();
        note.remove("id");

        assertThatThrownBy(() -> activityHandler.handle(create(note)))
                .isInstanceOf(InvalidActivityException.class)
                .hasMessage("Create has no object id");
        verifyNoInteractions(followedAccounts, remoteNotes);
    }

    @Test
    void ignoresCreateOfOtherTypes() {
        ObjectNode note = note();
        note.put("type", "Article");

        activityHandler.handle(create(note));

        verifyNoInteractions(followedAccounts, remoteNotes);
    }

    @Test
    void ignoresCreateByLink() {
        activityHandler.handle(new IncomingActivity(CREATE_ID, "Create", ALICE,
                ActivityObject.reference(NOTE_ID)));

        verifyNoInteractions(followedAccounts, remoteNotes);
    }

    @Test
    void rejectsANoteOnAnotherHost() {
        ObjectNode note = note();
        note.put("id", "https://evil.example/users/alice/statuses/1");

        assertThatThrownBy(() -> activityHandler.handle(create(note)))
                .isInstanceOf(InvalidActivityException.class)
                .hasMessage("Note is not on the actor's host");
        verifyNoInteractions(followedAccounts, remoteNotes);
    }

    @Test
    void rejectsAReplyOnAnotherHostRatherThanIgnoringIt() {
        ObjectNode note = note();
        note.put("id", "https://evil.example/users/alice/statuses/1");
        note.put("inReplyTo", "https://remote.test/users/bob/statuses/9");

        assertThatThrownBy(() -> activityHandler.handle(create(note)))
                .isInstanceOf(InvalidActivityException.class)
                .hasMessage("Note is not on the actor's host");
        verifyNoInteractions(followedAccounts, remoteNotes);
    }

    @Test
    void acceptsANoteOnTheActorsHostInAnyLetterCase() {
        ObjectNode note = note();
        note.put("id", "https://REMOTE.test/users/alice/statuses/1");

        activityHandler.handle(create(note));

        verify(remoteNotes).receive(eq(ALICE_ACCOUNT_ID), any());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "javascript://remote.test/%0aalert(1)",
            "http://remote.test/users/alice/statuses/1"})
    void rejectsANoteWhoseIdIsNotHttps(String id) {
        ObjectNode note = note();
        note.put("id", id);

        assertThatThrownBy(() -> activityHandler.handle(create(note)))
                .isInstanceOf(InvalidActivityException.class)
                .hasMessage("Note id is not an https URL");
        verifyNoInteractions(followedAccounts, remoteNotes);
    }

    @Test
    void acceptsAnHttpsNoteIdInAnyLetterCase() {
        ObjectNode note = note();
        note.put("id", "HTTPS://remote.test/users/alice/statuses/1");

        activityHandler.handle(create(note));

        verify(remoteNotes).receive(eq(ALICE_ACCOUNT_ID), any());
    }

    @Test
    void rejectsANoteAttributedToAnotherActor() {
        ObjectNode note = note();
        note.put("attributedTo", BOB.toString());

        assertThatThrownBy(() -> activityHandler.handle(create(note)))
                .isInstanceOf(InvalidActivityException.class)
                .hasMessage("Note is attributed to another actor");
        verifyNoInteractions(followedAccounts, remoteNotes);
    }

    @Test
    void ignoresANoteWithoutContent() {
        ObjectNode note = note();
        note.remove("content");

        activityHandler.handle(create(note));

        verifyNoInteractions(followedAccounts, remoteNotes);
    }

    @Test
    void ignoresANoteWithBlankContent() {
        ObjectNode note = note();
        note.put("content", "  ");

        activityHandler.handle(create(note));

        verifyNoInteractions(followedAccounts, remoteNotes);
    }

    @Test
    void ignoresAReply() {
        ObjectNode note = note();
        note.put("inReplyTo", "https://remote.test/users/bob/statuses/9");

        activityHandler.handle(create(note));

        verifyNoInteractions(followedAccounts, remoteNotes);
    }

    @Test
    void ignoresANoteThatIsNotPublic() {
        ObjectNode note = note();
        note.remove("to");

        activityHandler.handle(create(note));

        verifyNoInteractions(followedAccounts, remoteNotes);
    }

    @Test
    void ignoresAndLogsANoteFromAnAccountThatIsNotFollowed(CapturedOutput output) {
        when(followedAccounts.acceptedAccountId(ALICE)).thenReturn(Optional.empty());

        activityHandler.handle(create(note()));

        verifyNoInteractions(remoteNotes);
        assertThat(output).contains("Create from an account that is not followed: "
                + "actor=https://remote.test/users/alice, note=https://remote.test/users/alice/statuses/1");
    }

    @Test
    void logsANoteThatIsAlreadyStored(CapturedOutput output) {
        when(remoteNotes.receive(anyLong(), any())).thenReturn(ReceiveResult.ALREADY_STORED);

        activityHandler.handle(create(note()));

        assertThat(output).contains("Create of a note that is already stored: "
                + "note=https://remote.test/users/alice/statuses/1");
    }

    @Test
    void logsANoteItsAuthorAlreadyDeleted(CapturedOutput output) {
        when(remoteNotes.receive(anyLong(), any())).thenReturn(ReceiveResult.DELETED);

        activityHandler.handle(create(note()));

        assertThat(output).contains("Create of a deleted note: actor=https://remote.test/users/alice, "
                + "note=https://remote.test/users/alice/statuses/1");
    }

    @Test
    void deleteOfAMastodonTombstoneDeletesTheNote() {
        IncomingActivity delete = jsonMapper.readValue("""
                {
                  "id": "%s",
                  "type": "Delete",
                  "actor": "%s",
                  "to": ["https://www.w3.org/ns/activitystreams#Public"],
                  "object": {
                    "id": "%s",
                    "type": "Tombstone",
                    "atomUri": "%s"
                  }
                }
                """.formatted(DELETE_ID, ALICE, NOTE_ID, NOTE_ID), IncomingActivity.class);

        activityHandler.handle(delete);

        verify(remoteNotes).delete(ALICE, NOTE_ID);
    }

    @Test
    void deleteByLinkDeletesTheNote() {
        activityHandler.handle(new IncomingActivity(DELETE_ID, "Delete", ALICE,
                ActivityObject.reference(NOTE_ID)));

        verify(remoteNotes).delete(ALICE, NOTE_ID);
    }

    @Test
    void deleteOfTheActorItselfIsPassedOnLikeAnyOther() {
        activityHandler.handle(new IncomingActivity(DELETE_ID, "Delete", ALICE, ActivityObject.reference(ALICE)));

        verify(remoteNotes).delete(ALICE, ALICE);
    }

    @Test
    void rejectsDeleteWithoutObject() {
        assertThatThrownBy(() -> activityHandler.handle(new IncomingActivity(DELETE_ID, "Delete", ALICE,
                null)))
                .isInstanceOf(InvalidActivityException.class)
                .hasMessage("Delete has no object id");
        verifyNoInteractions(remoteNotes);
    }

    @Test
    void rejectsDeleteWhoseObjectHasNoId() {
        IncomingActivity delete = new IncomingActivity(DELETE_ID, "Delete", ALICE,
                new ActivityObject(null, "Tombstone", null, null));

        assertThatThrownBy(() -> activityHandler.handle(delete))
                .isInstanceOf(InvalidActivityException.class)
                .hasMessage("Delete has no object id");
        verifyNoInteractions(remoteNotes);
    }

    @Test
    void updateOfAMastodonPersonRefreshesTheAccount(CapturedOutput output) {
        IncomingActivity update = jsonMapper.readValue("""
                {
                  "id": "%s",
                  "type": "Update",
                  "actor": "%s",
                  "to": ["https://www.w3.org/ns/activitystreams#Public"],
                  "object": {
                    "id": "%s",
                    "type": "Person",
                    "inbox": "%s",
                    "name": "Alice"
                  }
                }
                """.formatted(UPDATE_ID, ALICE, ALICE, ALICE_INBOX), IncomingActivity.class);

        activityHandler.handle(update);

        verify(remoteAccounts).refresh(ALICE);
        assertThat(output).doesNotContain("Update from an unknown account");
    }

    @ParameterizedTest
    @ValueSource(strings = {"Application", "Group", "Organization", "Person", "Service"})
    void updateOfAnyActorTypeRefreshesTheAccount(String type) {
        activityHandler.handle(new IncomingActivity(UPDATE_ID, "Update", ALICE,
                new ActivityObject(ALICE, type, null, null)));

        verify(remoteAccounts).refresh(ALICE);
    }

    @Test
    void ignoresAnUpdateOfANote() {
        activityHandler.handle(new IncomingActivity(UPDATE_ID, "Update", ALICE,
                new ActivityObject(NOTE_ID, "Note", null, null)));

        verifyNoInteractions(remoteAccounts);
    }

    @Test
    void ignoresAnUpdateByLink() {
        activityHandler.handle(new IncomingActivity(UPDATE_ID, "Update", ALICE, ActivityObject.reference(ALICE)));

        verifyNoInteractions(remoteAccounts);
    }

    @Test
    void rejectsUpdateWithoutObject() {
        assertThatThrownBy(() -> activityHandler.handle(
                new IncomingActivity(UPDATE_ID, "Update", ALICE, null)))
                .isInstanceOf(InvalidActivityException.class)
                .hasMessage("Update has no object id");
        verifyNoInteractions(remoteAccounts);
    }

    @Test
    void rejectsUpdateWhoseObjectHasNoId() {
        IncomingActivity update = new IncomingActivity(UPDATE_ID, "Update", ALICE,
                new ActivityObject(null, "Person", null, null));

        assertThatThrownBy(() -> activityHandler.handle(update))
                .isInstanceOf(InvalidActivityException.class)
                .hasMessage("Update has no object id");
        verifyNoInteractions(remoteAccounts);
    }

    @Test
    void rejectsAnUpdateOfAnotherActor() {
        IncomingActivity update = new IncomingActivity(UPDATE_ID, "Update", ALICE,
                new ActivityObject(BOB, "Person", null, null));

        assertThatThrownBy(() -> activityHandler.handle(update))
                .isInstanceOf(InvalidActivityException.class)
                .hasMessage("Updated actor does not match the Update actor");
        verifyNoInteractions(remoteAccounts);
    }

    @Test
    void logsAnUpdateFromAnUnknownAccount(CapturedOutput output) {
        when(remoteAccounts.refresh(ALICE)).thenReturn(false);

        activityHandler.handle(new IncomingActivity(UPDATE_ID, "Update", ALICE,
                new ActivityObject(ALICE, "Person", null, null)));

        assertThat(output).contains("Update from an unknown account: actor=https://remote.test/users/alice");
    }

    @Test
    void asksForARetryWhenTheActorCannotBeFetched() {
        RemoteFetchException failure = new  RemoteFetchException("unreachable");
        when(remoteAccounts.refresh(ALICE)).thenThrow(failure);

        assertThatThrownBy(() -> activityHandler.handle(new IncomingActivity(UPDATE_ID, "Update", ALICE,
                new ActivityObject(ALICE, "Person", null, null))))
                .isInstanceOf(RetryLaterException.class)
                .hasMessage("Cannot fetch actor https://remote.test/users/alice")
                .cause().isSameAs(failure);
    }

    @Test
    void likeOfAMastodonShapeIsPassedOn() {
        IncomingActivity like = jsonMapper.readValue("""
                {
                  "@context": "https://www.w3.org/ns/activitystreams",
                  "id": "%s",
                  "type": "Like",
                  "actor": "%s",
                  "object": "%s"
                }
                """.formatted(LIKE_ID, ALICE, MY_NOTE), IncomingActivity.class);

        activityHandler.handle(like);

        verify(noteLikes).like(ALICE, MY_NOTE);
    }

    @Test
    void likeOfAnEmbeddedObjectIsPassedOn() {
        activityHandler.handle(new IncomingActivity(LIKE_ID, "Like", ALICE,
                new ActivityObject(MY_NOTE, "Note", null, null)));

        verify(noteLikes).like(ALICE, MY_NOTE);
    }

    @Test
    void rejectsLikeWithoutObject() {
        assertThatThrownBy(() -> activityHandler.handle(new IncomingActivity(LIKE_ID, "Like", ALICE, null)))
                .isInstanceOf(InvalidActivityException.class)
                .hasMessage("Like has no object id");
        verifyNoInteractions(noteLikes);
    }

    @Test
    void rejectsLikeWhoseObjectHasNoId() {
        IncomingActivity like = new IncomingActivity(LIKE_ID, "Like", ALICE,
                new ActivityObject(null, "Note", null, null));

        assertThatThrownBy(() -> activityHandler.handle(like))
                .isInstanceOf(InvalidActivityException.class)
                .hasMessage("Like has no object id");
        verifyNoInteractions(noteLikes);
    }

    @Test
    void undoOfAMastodonLikeUnlikesTheNote(CapturedOutput output) {
        IncomingActivity undo = jsonMapper.readValue("""
                {
                  "@context": "https://www.w3.org/ns/activitystreams",
                  "id": "%s",
                  "type": "Undo",
                  "actor": "%s",
                  "object": {
                    "id": "%s",
                    "type": "Like",
                    "actor": "%s",
                    "object": "%s"
                  }
                }
                """.formatted(UNDO_LIKE_ID, ALICE, LIKE_ID, ALICE, MY_NOTE), IncomingActivity.class);

        activityHandler.handle(undo);

        verify(noteLikes).unlike(ALICE, MY_NOTE);
        verify(followerRepository, never()).remove(any(), any());
        assertThat(output).doesNotContain("Undo matched no");
    }

    @Test
    void logsAnUndoThatMatchesNoLike(CapturedOutput output) {
        when(noteLikes.unlike(ALICE, MY_NOTE)).thenReturn(false);

        activityHandler.handle(new IncomingActivity(UNDO_LIKE_ID, "Undo", ALICE,
                new ActivityObject(LIKE_ID, "Like", ALICE, MY_NOTE)));

        assertThat(output).contains("Undo matched no like: actor=https://remote.test/users/alice, "
                + "note=https://jastodon.test/users/yue/statuses/7c0e4a52-3f1d-4b8e-9a6c-2d5f8e1b0a93");
    }

    @Test
    void rejectsUndoOfALikeWithoutActor() {
        IncomingActivity undo = new IncomingActivity(UNDO_LIKE_ID, "Undo", ALICE,
                new ActivityObject(LIKE_ID, "Like", null, MY_NOTE));

        assertThatThrownBy(() -> activityHandler.handle(undo))
                .isInstanceOf(InvalidActivityException.class)
                .hasMessage("Undone Like has no actor");
        verifyNoInteractions(noteLikes);
    }

    @Test
    void rejectsUndoOfAnotherActorsLike() {
        IncomingActivity undo = new IncomingActivity(UNDO_LIKE_ID, "Undo", ALICE,
                new ActivityObject(LIKE_ID, "Like", BOB, MY_NOTE));

        assertThatThrownBy(() -> activityHandler.handle(undo))
                .isInstanceOf(InvalidActivityException.class)
                .hasMessage("Undone Like actor does not match the Undo actor");
        verifyNoInteractions(noteLikes);
    }

    @Test
    void rejectsUndoOfALikeWithoutObject() {
        IncomingActivity undo = new IncomingActivity(UNDO_LIKE_ID, "Undo", ALICE,
                new ActivityObject(LIKE_ID, "Like", ALICE, null));

        assertThatThrownBy(() -> activityHandler.handle(undo))
                .isInstanceOf(InvalidActivityException.class)
                .hasMessage("Undone Like has no object");
        verifyNoInteractions(noteLikes);
    }

    private ObjectNode note() {
        return (ObjectNode) jsonMapper.readTree(PUBLIC_NOTE);
    }

    private IncomingActivity create(JsonNode note) {
        return jsonMapper.readValue("""
                {"id": "%s", "type": "Create", "actor": "%s", "object": %s}
                """.formatted(CREATE_ID, ALICE, note), IncomingActivity.class);
    }
}

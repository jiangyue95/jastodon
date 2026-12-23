package com.yue.jastodon.federation.inbox;

import com.yue.jastodon.federation.FederationProperties;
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
import com.yue.jastodon.federation.timeline.RemoteNotes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Component
public class ActivityHandler {

    private static final Logger log = LoggerFactory.getLogger(ActivityHandler.class);
    private static final Set<String> ACTOR_TYPES = Set.of("Application", "Group", "Organization", "Person", "Service");

    private final FederationProperties federationProperties;
    private final RemoteActorFetcher remoteActorFetcher;
    private final FollowerRepository followerRepository;
    private final DeliveryRepository deliveryRepository;
    private final JsonMapper jsonMapper;
    private final Clock clock;
    private final TransactionTemplate transactionTemplate;
    private final FollowReplies followReplies;
    private final FollowedAccounts followedAccounts;
    private final RemoteNotes remoteNotes;
    private final RemoteAccounts remoteAccounts;
    private final NoteLikes noteLikes;
    private final Map<String, ActivityTypeHandler> handlersByType;

    public ActivityHandler(
            FederationProperties federationProperties,
            RemoteActorFetcher remoteActorFetcher,
            FollowerRepository followerRepository,
            DeliveryRepository deliveryRepository,
            JsonMapper jsonMapper,
            Clock clock,
            TransactionTemplate transactionTemplate,
            FollowReplies followReplies,
            FollowedAccounts followedAccounts,
            RemoteNotes remoteNotes,
            RemoteAccounts remoteAccounts,
            NoteLikes noteLikes,
            List<ActivityTypeHandler> handlers) {
        this.federationProperties = federationProperties;
        this.remoteActorFetcher = remoteActorFetcher;
        this.followerRepository = followerRepository;
        this.deliveryRepository = deliveryRepository;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
        this.transactionTemplate = transactionTemplate;
        this.followReplies = followReplies;
        this.followedAccounts = followedAccounts;
        this.remoteNotes = remoteNotes;
        this.remoteAccounts = remoteAccounts;
        this.noteLikes = noteLikes;
        this.handlersByType = handlers.stream()
                .collect(Collectors.toMap(ActivityTypeHandler::type, Function.identity()));
    }

    public void handle(IncomingActivity activity) {
        ActivityTypeHandler handler = handlersByType.get(activity.type());
        if (handler != null) {
            handler.handle(activity);
            return;
        }

        if ("Follow".equals(activity.type())) {
            handleFollow(activity);
        } else if ("Undo".equals(activity.type())) {
            handleUndo(activity);
        } else if ("Accept".equals(activity.type())) {
            handleAccept(activity);
        } else if ("Reject".equals(activity.type())) {
            handleReject(activity);
        } else if ("Create".equals(activity.type())) {
            handleCreate(activity);
        } else if ("Delete".equals(activity.type())) {
            handleDelete(activity);
        } else if ("Update".equals(activity.type())) {
            handleUpdate(activity);
        }
    }

    private void handleFollow(IncomingActivity follow) {
        if (follow.id() == null) {
            throw new InvalidActivityException("Follow has no id");
        }
        if (follow.object() == null || follow.object().id() == null) {
            throw new InvalidActivityException("Follow has no object id");
        }
        if (!federationProperties.actorId().equals(follow.object().id())) {
            return;
        }
        RemoteActor actor = fetchActor(follow.actor());
        Instant now = clock.instant();
        AcceptFollow accept = AcceptFollow.of(federationProperties.actorId(), follow.id(), follow.actor());
        String body = jsonMapper.writeValueAsString(accept);
        transactionTemplate.executeWithoutResult(status -> {
            followerRepository.save(new Follower(follow.actor(), actor.inbox(), follow.id(), now));
            deliveryRepository.enqueue(actor.inbox(), body, now);
        });
    }

    private void handleUndo(IncomingActivity undo) {
        if (undo.object() == null || undo.object().id() == null) {
            throw new InvalidActivityException("Undo has no object id");
        }
        if (undo.object().type() != null) {
            if ("Like".equals(undo.object().type())) {
                handleUndoLike(undo);
                return;
            }
            if (!"Follow".equals(undo.object().type())) {
                return;
            }
            if (undo.object().actor() == null) {
                throw new InvalidActivityException("Undone Follow has no actor");
            }
            if (!undo.actor().equals(undo.object().actor())) {
                throw new InvalidActivityException("Undone Follow actor does not match the Undo actor");
            }
            if (undo.object().object() == null) {
                throw new InvalidActivityException("Undone Follow has no object");
            }
            if (!federationProperties.actorId().equals(undo.object().object())) {
                return;
            }
        }
        if (!followerRepository.remove(undo.actor(), undo.object().id())) {
            log.info("Undo matched no follower: actor={}, follow={}", undo.actor(), undo.object().id());
        }
    }

    private void handleAccept(IncomingActivity accept) {
        if (accept.object() == null || accept.object().id() == null) {
            throw new InvalidActivityException("Accept has no object id");
        }
        if (accept.object().type() != null && !"Follow".equals(accept.object().type())) {
            return;
        }
        if (!followReplies.accept(accept.actor(), accept.object().id())) {
            log.info("Accept matched no follow request: actor={}, follow={}", accept.actor(), accept.object().id());
        }
    }

    private void handleReject(IncomingActivity reject) {
        if (reject.object() == null || reject.object().id() == null) {
            throw new InvalidActivityException("Reject has no object id");
        }
        if (reject.object().type() != null && !"Follow".equals(reject.object().type())) {
            return;
        }
        if (!followReplies.reject(reject.actor(), reject.object().id())) {
            log.info("Reject matched no follow request: actor={}, follow={}", reject.actor(), reject.object().id());
        }
    }

    private void handleCreate(IncomingActivity create) {
        ActivityObject note = create.object();
        if (note == null || note.id() == null) {
            throw new InvalidActivityException("Create has no object id");
        }
        if (!"Note".equals(note.type())) {
            return;
        }
        if (!"https".equalsIgnoreCase(note.id().getScheme())) {
            throw new InvalidActivityException("Note id is not an https URL");
        }
        if (!create.actor().getHost().equalsIgnoreCase(note.id().getHost())) {
            throw new InvalidActivityException("Note is not on the actor's host");
        }
        if (note.isAttributedToOtherThan(create.actor())) {
            throw new InvalidActivityException("Note is attributed to another actor");
        }
        if (note.content() == null || note.content().isBlank() || note.isReply() || !note.isPublic()) {
            return;
        }
        Optional<Long> accountId = followedAccounts.acceptedAccountId(create.actor());
        if (accountId.isEmpty()) {
            log.info("Create from an account that is not followed: actor={}, note={}", create.actor(), note.id());
            return;
        }
        IncomingNote incoming = new IncomingNote(
                note.id(),
                note.urlHref(),
                note.summary(),
                note.content(),
                note.publishedInstant());
        switch(remoteNotes.receive(accountId.get(), incoming)) {
            case STORED -> {
            }
            case ALREADY_STORED -> log.info("Create of a note that is already stored: note={}", note.id());
            case DELETED -> log.info("Create of a deleted note: actor={}, note={}", create.actor(), note.id());
        }
    }

    private void handleDelete(IncomingActivity delete) {
        if (delete.object() == null || delete.object().id() == null) {
            throw new InvalidActivityException("Delete has no object id");
        }
        remoteNotes.delete(delete.actor(), delete.object().id());
    }

    private void handleUpdate(IncomingActivity update) {
        ActivityObject object = update.object();
        if (object == null || object.id() == null) {
            throw new InvalidActivityException("Update has no object id");
        }
        if (object.type() == null || !ACTOR_TYPES.contains(object.type())) {
            return;
        }
        if (!update.actor().equals(object.id())) {
            throw new InvalidActivityException("Updated actor does not match the Update actor");
        }
        boolean refreshed;
        try {
            refreshed = remoteAccounts.refresh(update.actor());
        } catch (RemoteFetchException e) {
            throw new RetryLaterException("Cannot fetch actor " + update.actor(), e);
        }
        if (!refreshed) {
            log.info("Update from an unknown account: actor={}", update.actor());
        }
    }

    private void handleUndoLike(IncomingActivity undo) {
        ActivityObject like = undo.object();
        if (like.actor() == null) {
            throw new InvalidActivityException("Undone Like has no actor");
        }
        if (!undo.actor().equals(like.actor())) {
            throw new InvalidActivityException("Undone Like actor does not match the Undo actor");
        }
        if (like.object() == null) {
            throw new InvalidActivityException("Undone Like has no object");
        }
        if (!noteLikes.unlike(undo.actor(), like.object())) {
            log.info("Undo matched no like: actor={}, note={}", undo.actor(), like.object());
        }
    }

    private RemoteActor fetchActor(URI actorId) {
        try {
            return remoteActorFetcher.fetch(actorId);
        } catch (RemoteFetchException e) {
            throw new RetryLaterException("Cannot fetch actor " + actorId, e);
        }
    }
}

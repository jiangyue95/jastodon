package com.yue.jastodon.federation.inbox;

import com.yue.jastodon.federation.FederationProperties;
import com.yue.jastodon.federation.follower.FollowerRepository;
import com.yue.jastodon.federation.note.NoteLikes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
class UndoHandler implements ActivityTypeHandler {

    private static final Logger log = LoggerFactory.getLogger(UndoHandler.class);

    private final FederationProperties federationProperties;
    private final FollowerRepository followerRepository;
    private final NoteLikes noteLikes;

    UndoHandler(
            FederationProperties federationProperties,
            FollowerRepository followerRepository,
            NoteLikes noteLikes) {
        this.federationProperties = federationProperties;
        this.followerRepository = followerRepository;
        this.noteLikes = noteLikes;
    }

    @Override
    public String type() {
        return "Undo";
    }

    @Override
    public void handle(IncomingActivity undo) {
        ActivityObject object = undo.object();
        if (object == null || object.id() == null) {
            throw new InvalidActivityException("Undo has no object id");
        }
        if (object.type() == null || "Follow".equals(object.type())) {
            undoFollow(undo);
        } else if ("Like".equals(object.type())) {
            undoLike(undo);
        }
    }

    private void undoFollow(IncomingActivity undo) {
        ActivityObject follow = undo.object();
        if (follow.type() != null) {
            if (follow.actor() == null) {
                throw new InvalidActivityException("Undone Follow has no actor");
            }
            if (!undo.actor().equals(follow.actor())) {
                throw new InvalidActivityException("Undone Follow actor does not match the Undo actor");
            }
            if (follow.object() == null) {
                throw new InvalidActivityException("Undone Follow has no object");
            }
            if (!federationProperties.actorId().equals(follow.object())) {
                return;
            }
        }
        if (!followerRepository.remove(undo.actor(), follow.id())) {
            log.info("Undo matched no follower: actor={}, follow={}", undo.actor(), follow.id());
        }
    }

    private void undoLike(IncomingActivity undo) {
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
}

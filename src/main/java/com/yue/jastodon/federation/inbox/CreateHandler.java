package com.yue.jastodon.federation.inbox;

import com.yue.jastodon.federation.following.FollowedAccounts;
import com.yue.jastodon.federation.timeline.IncomingNote;
import com.yue.jastodon.federation.timeline.RemoteNotes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Optional;

@Component
class CreateHandler implements ActivityTypeHandler {

    private static final Logger log = LoggerFactory.getLogger(CreateHandler.class);

    private final FollowedAccounts followedAccounts;
    private final RemoteNotes remoteNotes;

    CreateHandler(FollowedAccounts followedAccounts, RemoteNotes remoteNotes) {
        this.followedAccounts = followedAccounts;
        this.remoteNotes = remoteNotes;
    }

    @Override
    public String type() {
        return "Create";
    }

    @Override
    public void handle(IncomingActivity create) {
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
}

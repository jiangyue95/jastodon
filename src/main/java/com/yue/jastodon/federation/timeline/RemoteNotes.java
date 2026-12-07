package com.yue.jastodon.federation.timeline;

import org.springframework.stereotype.Component;
import org.springframework.util.IdGenerator;

import java.time.Clock;

@Component
public class RemoteNotes {

    private final RemoteNoteRepository remoteNoteRepository;
    private final IdGenerator idGenerator;
    private final Clock clock;

    RemoteNotes(RemoteNoteRepository remoteNoteRepository, IdGenerator idGenerator, Clock clock) {
        this.remoteNoteRepository = remoteNoteRepository;
        this.idGenerator = idGenerator;
        this.clock = clock;
    }

    public boolean receive(long remoteAccountId, IncomingNote note) {
        return false;
    }
}

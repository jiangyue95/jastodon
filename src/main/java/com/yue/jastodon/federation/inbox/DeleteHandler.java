package com.yue.jastodon.federation.inbox;

import com.yue.jastodon.federation.timeline.RemoteNotes;
import org.springframework.stereotype.Component;

@Component
class DeleteHandler implements ActivityTypeHandler {

    private final RemoteNotes remoteNotes;

    DeleteHandler(RemoteNotes remoteNotes) {
        this.remoteNotes = remoteNotes;
    }

    @Override
    public String type() {
        return "Delete";
    }

    @Override
    public void handle(IncomingActivity delete) {
        if (delete.object() == null || delete.object().id() == null) {
            throw new InvalidActivityException("Delete has no object id");
        }
        remoteNotes.delete(delete.actor(), delete.object().id());
    }
}

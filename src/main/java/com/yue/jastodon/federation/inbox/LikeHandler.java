package com.yue.jastodon.federation.inbox;

import com.yue.jastodon.federation.note.NoteLikes;
import org.springframework.stereotype.Component;

@Component
class LikeHandler implements ActivityTypeHandler{

    private final NoteLikes noteLikes;

    LikeHandler(NoteLikes noteLikes) {
        this.noteLikes = noteLikes;
    }

    @Override
    public String type() {
        return "Like";
    }

    @Override
    public void handle(IncomingActivity like) {
        if (like.object() == null || like.object().id() == null) {
            throw new InvalidActivityException("Like has no object id");
        }
        noteLikes.like(like.actor(), like.object().id());
    }
}

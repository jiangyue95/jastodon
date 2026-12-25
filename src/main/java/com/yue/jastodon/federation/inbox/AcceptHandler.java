package com.yue.jastodon.federation.inbox;

import com.yue.jastodon.federation.following.FollowReplies;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
class AcceptHandler implements ActivityTypeHandler {

    private static final Logger log = LoggerFactory.getLogger(AcceptHandler.class);

    private final FollowReplies followReplies;

    AcceptHandler(FollowReplies followReplies) {
        this.followReplies = followReplies;
    }

    @Override
    public String type() {
        return "Accept";
    }

    @Override
    public void handle(IncomingActivity accept) {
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
}

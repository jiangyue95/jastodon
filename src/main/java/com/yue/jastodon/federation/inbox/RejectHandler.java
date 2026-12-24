package com.yue.jastodon.federation.inbox;

import com.yue.jastodon.federation.following.FollowReplies;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
class RejectHandler implements ActivityTypeHandler {

    private static final Logger log = LoggerFactory.getLogger(RejectHandler.class);

    private final FollowReplies followReplies;

    RejectHandler(FollowReplies followReplies) {
        this.followReplies = followReplies;
    }

    @Override
    public String type() {
        return "Reject";
    }

    @Override
    public void handle(IncomingActivity reject) {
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
}

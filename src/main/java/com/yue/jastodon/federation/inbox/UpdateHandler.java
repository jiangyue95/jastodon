package com.yue.jastodon.federation.inbox;

import com.yue.jastodon.federation.following.RemoteAccounts;
import com.yue.jastodon.federation.remote.RemoteFetchException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Set;

@Component
class UpdateHandler implements ActivityTypeHandler {

    private static final Logger log = LoggerFactory.getLogger(UpdateHandler.class);
    private static final Set<String> ACTOR_TYPES = Set.of("Application", "Group", "Organization", "Person", "Service");

    private final RemoteAccounts remoteAccounts;

    UpdateHandler(RemoteAccounts remoteAccounts) {
        this.remoteAccounts = remoteAccounts;
    }

    @Override
    public String type() {
        return "Update";
    }

    @Override
    public void handle(IncomingActivity update) {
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
}

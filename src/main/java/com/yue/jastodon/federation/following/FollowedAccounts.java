package com.yue.jastodon.federation.following;

import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.Optional;

@Component
public class FollowedAccounts {

    private final FollowRepository followRepository;

    FollowedAccounts(FollowRepository followRepository) {
        this.followRepository = followRepository;
    }

    public Optional<Long> acceptedAccountId(URI actorId) {
        return followRepository.findAcceptedAccountId(actorId);
    }
}

package com.yue.jastodon.federation.following;

import com.yue.jastodon.federation.remote.RemoteActorFetcher;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.time.Clock;

@Component
public class RemoteAccounts {

    private final RemoteAccountRepository remoteAccountRepository;
    private final RemoteActorFetcher remoteActorFetcher;
    private final Clock clock;

    RemoteAccounts(RemoteAccountRepository remoteAccountRepository, RemoteActorFetcher remoteActorFetcher, Clock clock) {
        this.remoteAccountRepository = remoteAccountRepository;
        this.remoteActorFetcher = remoteActorFetcher;
        this.clock = clock;
    }

    public boolean refresh(URI actorId) {
        return false;
    }
}

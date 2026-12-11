package com.yue.jastodon.federation.following;

import com.yue.jastodon.federation.remote.RemoteActor;
import com.yue.jastodon.federation.remote.RemoteActorFetcher;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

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
        if (remoteAccountRepository.findByActorId(actorId).isEmpty()) {
            return false;
        }
        RemoteActor actor = remoteActorFetcher.fetch(actorId);
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        return remoteAccountRepository.updateProfile(actorId, actor.inbox(), actor.name(), actor.avatarUrl(), now);
    }
}

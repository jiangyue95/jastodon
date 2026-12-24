package com.yue.jastodon.federation.inbox;

import com.yue.jastodon.federation.FederationProperties;
import com.yue.jastodon.federation.delivery.DeliveryRepository;
import com.yue.jastodon.federation.follower.Follower;
import com.yue.jastodon.federation.follower.FollowerRepository;
import com.yue.jastodon.federation.remote.RemoteActor;
import com.yue.jastodon.federation.remote.RemoteActorFetcher;
import com.yue.jastodon.federation.remote.RemoteFetchException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;

@Component
class FollowHandler implements ActivityTypeHandler {

    private final FederationProperties federationProperties;
    private final Clock clock;
    private final JsonMapper jsonMapper;
    private final TransactionTemplate transactionTemplate;
    private final FollowerRepository followerRepository;
    private final DeliveryRepository deliveryRepository;
    private final RemoteActorFetcher remoteActorFetcher;

    FollowHandler(
            FederationProperties federationProperties,
            Clock clock,
            JsonMapper jsonMapper,
            TransactionTemplate transactionTemplate,
            FollowerRepository followerRepository,
            DeliveryRepository deliveryRepository,
            RemoteActorFetcher remoteActorFetcher) {
        this.federationProperties = federationProperties;
        this.clock = clock;
        this.jsonMapper = jsonMapper;
        this.transactionTemplate = transactionTemplate;
        this.followerRepository = followerRepository;
        this.deliveryRepository = deliveryRepository;
        this.remoteActorFetcher = remoteActorFetcher;
    }

    @Override
    public String type() {
        return "Follow";
    }

    @Override
    public void handle(IncomingActivity follow) {
        if (follow.id() == null) {
            throw new InvalidActivityException("Follow has no id");
        }
        if (follow.object() == null || follow.object().id() == null) {
            throw new InvalidActivityException("Follow has no object id");
        }
        if (!federationProperties.actorId().equals(follow.object().id())) {
            return;
        }
        RemoteActor actor = fetchActor(follow.actor());
        Instant now = clock.instant();
        AcceptFollow accept = AcceptFollow.of(federationProperties.actorId(), follow.id(), follow.actor());
        String body = jsonMapper.writeValueAsString(accept);
        transactionTemplate.executeWithoutResult(status -> {
            followerRepository.save(new Follower(follow.actor(), actor.inbox(), follow.id(), now));
            deliveryRepository.enqueue(actor.inbox(), body, now);
        });
    }

    private RemoteActor fetchActor(URI actorId) {
        try {
            return remoteActorFetcher.fetch(actorId);
        } catch (RemoteFetchException e) {
            throw new RetryLaterException("Cannot fetch actor " + actorId, e);
        }
    }
}

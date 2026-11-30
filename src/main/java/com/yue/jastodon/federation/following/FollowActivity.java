package com.yue.jastodon.federation.following;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.net.URI;
import java.util.UUID;

record FollowActivity(
        @JsonProperty("@context") @JsonInclude(JsonInclude.Include.NON_NULL) String context,
        URI id,
        String type,
        URI actor,
        URI object) {

    private static final String ACTIVITY_STREAMS_CONTEXT = "https://www.w3.org/ns/activitystreams";

    static FollowActivity of(URI actorId, UUID id, URI targetActorId) {
        return withId(URI.create(actorId + "#follows/" + id), actorId, targetActorId);
    }

    static FollowActivity withId(URI id, URI actorId, URI targetActorId) {
        return new FollowActivity(
                ACTIVITY_STREAMS_CONTEXT,
                id,
                "Follow",
                actorId,
                targetActorId);
    }

    FollowActivity withoutContext() {
        return new FollowActivity(null, id, type, actor, object);
    }
}

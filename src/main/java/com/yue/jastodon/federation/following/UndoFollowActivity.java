package com.yue.jastodon.federation.following;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.net.URI;

record UndoFollowActivity(
        @JsonProperty("@context") String context,
        URI id,
        String type,
        URI actor,
        FollowActivity object) {

    private static final String ACTIVITY_STREAMS_CONTEXT = "https://www.w3.org/ns/activitystreams";

    static UndoFollowActivity of(FollowActivity follow) {
        return new UndoFollowActivity(
                ACTIVITY_STREAMS_CONTEXT,
                URI.create(follow.id() + "/undo"),
                "Undo",
                follow.actor(),
                follow.withoutContext());
    }
}

package com.yue.jastodon.federation.following;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.net.URI;

record UndoFollowActivity(
        @JsonProperty("@context") String context,
        URI id,
        String type,
        URI actor,
        FollowActivity object) {

    static UndoFollowActivity of(FollowActivity follow) {
        return new UndoFollowActivity(null, null, null, null, null);
    }
}

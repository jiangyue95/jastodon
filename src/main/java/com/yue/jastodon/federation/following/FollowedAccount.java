package com.yue.jastodon.federation.following;

record FollowedAccount(long followId, FollowState state, RemoteAccount account) {
}

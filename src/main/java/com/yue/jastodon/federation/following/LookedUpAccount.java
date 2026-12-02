package com.yue.jastodon.federation.following;

import java.util.Optional;

record LookedUpAccount(RemoteAccount account, Optional<FollowState> followState) {
}

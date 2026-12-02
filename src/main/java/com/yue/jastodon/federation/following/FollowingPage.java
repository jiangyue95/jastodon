package com.yue.jastodon.federation.following;

import java.util.List;
import java.util.Optional;

record FollowingPage(List<FollowedAccount> following, Optional<Long> next) {
}

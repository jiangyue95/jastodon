package com.yue.jastodon.federation.following;

record AccountItem(AccountResponse account, FollowState state) {

    static AccountItem of(FollowedAccount followed) {
        return new AccountItem(AccountResponse.of(followed.account()), followed.state());
    }

    static AccountItem of(LookedUpAccount found) {
        return new AccountItem(AccountResponse.of(found.account()), found.followState().orElse(null));
    }
}

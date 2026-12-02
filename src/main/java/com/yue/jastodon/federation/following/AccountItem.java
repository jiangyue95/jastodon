package com.yue.jastodon.federation.following;

record AccountItem(AccountResponse account, FollowState state) {

    static AccountItem of(FollowedAccount followed) {
        return new AccountItem(AccountResponse.of(followed.account()), followed.state());
    }
}

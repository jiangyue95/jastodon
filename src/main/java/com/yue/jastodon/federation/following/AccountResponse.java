package com.yue.jastodon.federation.following;

import java.net.URI;

record AccountResponse(long id, String acct, String name, URI avatarUrl) {

    static AccountResponse of(RemoteAccount account) {
        return new AccountResponse(account.id(), account.acct(), account.name(), account.avatarUrl());
    }
}

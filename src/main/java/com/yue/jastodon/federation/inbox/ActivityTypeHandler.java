package com.yue.jastodon.federation.inbox;

interface ActivityTypeHandler {

    String type();

    void handle(IncomingActivity activity);
}

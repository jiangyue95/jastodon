package com.yue.jastodon.federation.timeline;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.net.URI;
import java.time.Instant;

@Repository
class TombstoneRepository {

    private final JdbcClient jdbcClient;

    TombstoneRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    boolean save(long remoteAccountId, URI uri, Instant createdAt) {
        return false;
    }

    boolean exists(long remoteAccountId, URI uri) {
        return false;
    }
}

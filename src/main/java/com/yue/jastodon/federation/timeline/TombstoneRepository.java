package com.yue.jastodon.federation.timeline;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.net.URI;
import java.time.Instant;
import java.time.ZoneOffset;

@Repository
class TombstoneRepository {

    private final JdbcClient jdbcClient;

    TombstoneRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    boolean save(long remoteAccountId, URI uri, Instant createdAt) {
        return jdbcClient.sql("""
                              INSERT INTO tombstones (uri, remote_account_id, created_at)
                              VALUES (:uri, :remoteAccountId, :createdAt)
                              ON CONFLICT (uri, remote_account_id) DO NOTHING
                              """)
                .param("uri", uri.toString())
                .param("remoteAccountId", remoteAccountId)
                .param("createdAt", createdAt.atOffset(ZoneOffset.UTC))
                .update() > 0;
    }

    boolean exists(long remoteAccountId, URI uri) {
        return jdbcClient.sql("""
                              SELECT EXISTS (
                                  SELECT 1 FROM tombstones
                                  WHERE uri = :uri AND remote_account_id = :remoteAccountId
                              )
                              """)
                .param("uri", uri.toString())
                .param("remoteAccountId", remoteAccountId)
                .query(Boolean.class)
                .single();
    }
}

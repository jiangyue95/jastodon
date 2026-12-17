package com.yue.jastodon.federation.note;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.net.URI;
import java.time.Instant;
import java.util.UUID;

@Repository
class LikeRepository {

    private final JdbcClient jdbcClient;

    LikeRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    boolean save(UUID noteId, URI actorId, Instant likedAt) {
        return false;
    }

    boolean remove(UUID noteId, URI actorId) {
        return false;
    }
}

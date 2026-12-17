package com.yue.jastodon.federation.note;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.net.URI;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

@Repository
class LikeRepository {

    private final JdbcClient jdbcClient;

    LikeRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    boolean save(UUID noteId, URI actorId, Instant likedAt) {
        return jdbcClient.sql("""
                              INSERT INTO likes (note_id, actor_id, liked_at)
                              VALUES (:noteId, :actorId, :likedAt)
                              ON CONFLICT (note_id, actor_id) DO NOTHING
                              """)
                .param("noteId", noteId)
                .param("actorId", actorId.toString())
                .param("likedAt", likedAt.atOffset(ZoneOffset.UTC))
                .update() > 0;
    }

    boolean remove(UUID noteId, URI actorId) {
        return jdbcClient.sql("DELETE FROM likes WHERE note_id = :noteId AND actor_id = :actorId")
                .param("noteId", noteId)
                .param("actorId", actorId.toString())
                .update() > 0;
    }
}

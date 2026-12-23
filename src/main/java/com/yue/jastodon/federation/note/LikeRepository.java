package com.yue.jastodon.federation.note;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.net.URI;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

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

    Map<UUID, Long> countByNoteIds(Collection<UUID> noteIds) {
        if (noteIds.isEmpty()) {
            return Map.of();
        }
        return jdbcClient.sql("""
                       SELECT note_id, COUNT(*) AS like_count
                       FROM likes
                       WHERE note_id IN (:noteIds)
                       GROUP BY note_id
                       """)
                .param("noteIds", noteIds)
                .query((rs, rowNum) -> Map.entry(
                        rs.getObject("note_id", UUID.class),
                        rs.getLong("like_count")))
                .list()
                .stream()
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }
}

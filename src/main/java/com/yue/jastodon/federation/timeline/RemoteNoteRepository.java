package com.yue.jastodon.federation.timeline;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.net.URI;
import java.util.Optional;

@Repository
class RemoteNoteRepository {

    private final JdbcClient jdbcClient;

    public RemoteNoteRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    boolean save(RemoteNote note) {
        return false;
    }

    Optional<RemoteNote> findByUri(URI uri) {
        return Optional.empty();
    }
}

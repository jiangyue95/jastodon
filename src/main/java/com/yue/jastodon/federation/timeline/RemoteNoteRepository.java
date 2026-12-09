package com.yue.jastodon.federation.timeline;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.net.URI;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

@Repository
class RemoteNoteRepository {

    private final JdbcClient jdbcClient;

    public RemoteNoteRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    boolean save(RemoteNote note) {
        return jdbcClient.sql("""
                              INSERT INTO remote_notes (id, remote_account_id, uri, url, summary, untrusted_html,
                                                        published, received_at)
                              VALUES (:id, :remoteAccountId, :uri, :url, :summary, :untrustedHtml, :published,
                                      :receivedAt)
                              ON CONFLICT (uri) DO NOTHING
                              """)
                .param("id", note.id())
                .param("remoteAccountId", note.remoteAccountId())
                .param("uri", note.uri().toString())
                .param("url", note.url() == null ? null : note.url().toString())
                .param("summary", note.summary())
                .param("untrustedHtml", note.untrustedHtml())
                .param("published", note.published().atOffset(ZoneOffset.UTC))
                .param("receivedAt", note.receivedAt().atOffset(ZoneOffset.UTC))
                .update() > 0;
    }

    Optional<RemoteNote> findByUri(URI uri) {
        return jdbcClient.sql("""
                              SELECT id, remote_account_id, uri, url, summary, untrusted_html, published, received_at
                              FROM remote_notes
                              WHERE uri = :uri
                              """)
                .param("uri", uri.toString())
                .query(RemoteNoteRepository::mapRow)
                .optional();
    }

    boolean delete(URI actorId, URI uri) {
        return false;
    }

    private static RemoteNote mapRow(ResultSet rs, int rowNum) throws SQLException {
        String url = rs.getString("url");
        return new RemoteNote(
                rs.getObject("id", UUID.class),
                rs.getLong("remote_account_id"),
                URI.create(rs.getString("uri")),
                url == null ? null : URI.create(url),
                rs.getString("summary"),
                rs.getString("untrusted_html"),
                rs.getObject("published", OffsetDateTime.class).toInstant(),
                rs.getObject("received_at", OffsetDateTime.class).toInstant());
    }
}

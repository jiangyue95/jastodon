package com.yue.jastodon.federation.timeline;

import com.yue.jastodon.federation.note.NoteCursor;
import com.yue.jastodon.federation.timeline.HomeTimelineEntry.LocalEntry;
import com.yue.jastodon.federation.timeline.HomeTimelineEntry.RemoteEntry;
import com.yue.jastodon.federation.timeline.HomeTimelineEntry.RemoteEntry.Author;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.net.URI;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

@Repository
class HomeTimelineRepository {

    private final JdbcClient jdbcClient;

    HomeTimelineRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    List<HomeTimelineEntry> findFirstPage(int limit) {
        return jdbcClient.sql("""
                              (SELECT 'LOCAL' AS kind,
                                      n.id,
                                      n.content,
                                      n.published,
                                      NULL AS uri,
                                      NULL AS url,
                                      NULL AS summary,
                                      NULL AS author_acct,
                                      NULL AS author_name,
                                      NULL AS author_avatar_url
                               FROM notes n
                               ORDER BY n.published DESC, n.id DESC
                               LIMIT :limit)
                              UNION ALL
                              (SELECT 'REMOTE',
                                      r.id,
                                      r.untrusted_html,
                                      r.published,
                                      r.uri,
                                      r.url,
                                      r.summary,
                                      a.acct,
                                      a.name,
                                      a.avatar_url
                               FROM remote_notes r
                               JOIN remote_accounts a ON a.id = r.remote_account_id
                               JOIN follows f ON f.remote_account_id = a.id
                               WHERE f.state = 'ACCEPTED'
                               ORDER BY r.published DESC, r.id DESC
                               LIMIT :limit)
                              ORDER BY published DESC, id DESC
                              LIMIT :limit
                              """)
                .param("limit", limit)
                .query(HomeTimelineRepository::mapRow)
                .list();
    }

    List<HomeTimelineEntry> findPageAfter(NoteCursor after, int limit) {
        return jdbcClient.sql("""
                              (SELECT 'LOCAL' AS kind,
                                      n.id,
                                      n.content,
                                      n.published,
                                      NULL AS uri,
                                      NULL AS url,
                                      NULL AS summary,
                                      NULL AS author_acct,
                                      NULL AS author_name,
                                      NULL AS author_avatar_url
                               FROM notes n
                               WHERE (n.published, n.id) < (:published, :id)
                               ORDER BY n.published DESC, n.id DESC
                               LIMIT :limit)
                              UNION ALL
                              (SELECT 'REMOTE',
                                      r.id,
                                      r.untrusted_html,
                                      r.published,
                                      r.uri,
                                      r.url,
                                      r.summary,
                                      a.acct,
                                      a.name,
                                      a.avatar_url
                               FROM remote_notes r
                               JOIN remote_accounts a ON a.id = r.remote_account_id
                               JOIN follows f ON f.remote_account_id = a.id
                               WHERE f.state = 'ACCEPTED'
                                 AND (r.published, r.id) < (:published, :id)
                               ORDER BY r.published DESC, r.id DESC
                               LIMIT :limit)
                              ORDER BY published DESC, id DESC
                              LIMIT :limit
                              """)
                .param("published", after.published().atOffset(ZoneOffset.UTC))
                .param("id", after.id())
                .param("limit", limit)
                .query(HomeTimelineRepository::mapRow)
                .list();
    }

    private static HomeTimelineEntry mapRow(ResultSet rs, int rowNum) throws SQLException {
        String kind = rs.getString("kind");
        UUID id = rs.getObject("id", UUID.class);
        Instant published = rs.getObject("published", OffsetDateTime.class).toInstant();
        return switch (kind) {
            case "LOCAL" -> new LocalEntry(id, rs.getString("content"), published);
            case "REMOTE" -> new RemoteEntry(
                    id,
                    URI.create(rs.getString("uri")),
                    toUri(rs.getString("url")),
                    rs.getString("summary"),
                    rs.getString("content"),
                    published,
                    new Author(
                            rs.getString("author_acct"),
                            rs.getString("author_name"),
                            toUri(rs.getString("author_avatar_url"))));
            default -> throw new IllegalStateException("Unknown home timeline entry kind: " + kind);
        };
    }

    private static URI toUri(String value) {
        return value == null ? null : URI.create(value);
    }
}

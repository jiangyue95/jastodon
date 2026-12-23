package com.yue.jastodon.federation.timeline;

import com.yue.jastodon.AbstractIntegrationTest;
import com.yue.jastodon.federation.note.NoteCursor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.net.URI;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
class HomeTimelineServiceTest extends AbstractIntegrationTest {

    private static final URI ALICE = URI.create("https://mastodon.example/users/alice");
    private static final URI BOB = URI.create("https://mastodon.example/users/bob");
    private static final Instant FIRST = Instant.parse("2026-10-07T10:00:00Z");

    @Autowired
    HomeTimelineService homeTimelineService;

    @Autowired
    RemoteNoteRepository  remoteNoteRepository;

    @Autowired
    JdbcClient jdbcClient;

    long aliceId;

    @BeforeEach
    void setUp() {
        jdbcClient.sql("DELETE FROM likes").update();
        jdbcClient.sql("DELETE FROM notes").update();
        jdbcClient.sql("DELETE FROM tombstones").update();
        jdbcClient.sql("DELETE FROM remote_notes").update();
        jdbcClient.sql("DELETE FROM follows").update();
        jdbcClient.sql("DELETE FROM remote_accounts").update();
        aliceId = jdbcClient.sql("""
                                 INSERT INTO remote_accounts (actor_id, acct, inbox, fetched_at)
                                 VALUES (:actorId, 'alice@mastodon.example', :inbox, :fetchedAt)
                                 RETURNING id
                                 """)
                .param("actorId", ALICE.toString())
                .param("inbox", ALICE + "/inbox")
                .param("fetchedAt", FIRST.atOffset(ZoneOffset.UTC))
                .query(Long.class)
                .single();
        jdbcClient.sql("""
                       INSERT INTO follows (remote_account_id, follow_activity_id, state, requested_at)
                       VALUES (:remoteAccountId,
                               'https://jastodon.test/users/yue#follows' || gen_random_uuid(),
                               'ACCEPTED',
                               :requestedAt)
                       """)
                .param("remoteAccountId", aliceId)
                .param("requestedAt", FIRST.atOffset(ZoneOffset.UTC))
                .update();
    }

    @Test
    void aPageOfExactlyThePageSizeHasNoNext() {
        List<UUID> newestFirst = saveEntries(20);

        HomeTimelinePage page = homeTimelineService.firstPage();

        assertThat(page.entries()).extracting(HomeTimelineEntry::id).containsExactlyElementsOf(newestFirst);
        assertThat(page.next()).isEmpty();
    }

    @Test
    void firstPageStopsAtThePageSizeAndPointsAtItsLastEntry() {
        List<UUID> newestFirst = saveEntries(21);
        UUID twentieth = newestFirst.get(19);

        HomeTimelinePage page = homeTimelineService.firstPage();

        assertThat(page.entries())
                .extracting(HomeTimelineEntry::id)
                .containsExactlyElementsOf(newestFirst.subList(0, 20));
        assertThat(page.next()).contains(new NoteCursor(FIRST.plusSeconds(1), twentieth));
    }

    @Test
    void followingNextVisitsEveryEntryOnce() {
        List<UUID> newestFirst = saveEntries(45);

        HomeTimelinePage first = homeTimelineService.firstPage();
        HomeTimelinePage second = homeTimelineService.pageAfter(first.next().orElseThrow());
        HomeTimelinePage third = homeTimelineService.pageAfter(second.next().orElseThrow());

        List<HomeTimelineEntry> visited = new ArrayList<>();
        visited.addAll(first.entries());
        visited.addAll(second.entries());
        visited.addAll(third.entries());

        assertThat(visited).extracting(HomeTimelineEntry::id).containsExactlyElementsOf(newestFirst);
        assertThat(third.next()).isEmpty();
    }

    @Test
    void pageCarriesTheLikeCountsOfMyNotes() {
        List<UUID> newestFirst = saveEntries(3);
        UUID myNewest = newestFirst.get(0);
        UUID myOldest = newestFirst.get(2);
        like(myNewest, ALICE);
        like(myNewest, BOB);
        like(myOldest, ALICE);

        HomeTimelinePage page = homeTimelineService.firstPage();

        assertThat(page.likeCounts()).isEqualTo(Map.of(myNewest, 2L, myOldest, 1L));
    }

    @Test
    void likeCountsCoverOnlyTheEntriesOnThePage() {
        List<UUID> newestFirst = saveEntries(21);
        UUID nineteenth = newestFirst.get(18);
        UUID twentyFirst = newestFirst.get(20);
        like(nineteenth, ALICE);
        like(twentyFirst, ALICE);

        HomeTimelinePage first = homeTimelineService.firstPage();
        HomeTimelinePage second = homeTimelineService.pageAfter(first.next().orElseThrow());

        assertThat(first.likeCounts()).isEqualTo(Map.of(nineteenth, 1L));
        assertThat(second.likeCounts()).isEqualTo(Map.of(twentyFirst, 1L));
    }

    private void like(UUID noteId, URI actorId) {
        jdbcClient.sql("INSERT INTO likes (note_id, actor_id, liked_at) VALUES (:noteId, :actorId, :likedAt)")
                .param("noteId", noteId)
                .param("actorId", actorId.toString())
                .param("likedAt", FIRST.atOffset(ZoneOffset.UTC))
                .update();
    }

    /** Entries with an even number are my own notes, entries with an odd number are Alice's. */
    private List<UUID> saveEntries(int count) {
        List<UUID> ids = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            UUID id = new UUID(0, i);
            Instant published = FIRST.plusSeconds(i);
            if (i % 2 == 0) {
                jdbcClient.sql("INSERT INTO notes (id, content, published) VALUES (:id, :content, :published)")
                        .param("id", id)
                        .param("content", "note " + i)
                        .param("published", published.atOffset(ZoneOffset.UTC))
                        .update();
            } else {
                remoteNoteRepository.save(new RemoteNote(
                        id,
                        aliceId,
                        URI.create(ALICE + "/statuses/" + i),
                        null,
                        null,
                        "<p>note " + i + "</p>",
                        published,
                        published.plusSeconds(5)));
            }
            ids.add(id);
        }
        return ids.reversed();
    }
}

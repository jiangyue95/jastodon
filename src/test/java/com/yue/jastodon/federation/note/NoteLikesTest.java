package com.yue.jastodon.federation.note;

import com.yue.jastodon.AbstractIntegrationTest;
import com.yue.jastodon.federation.FederationProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class NoteLikesTest extends AbstractIntegrationTest {

    private static final UUID NOTE_ID = UUID.fromString("7c0e4a52-3f1d-4b8e-9a6c-2d5f8e1b0a93");
    private static final URI NOTE_URI =
            URI.create("https://jastodon.test/users/yue/statuses/7c0e4a52-3f1d-4b8e-9a6c-2d5f8e1b0a93");
    private static final URI UNKNOWN_NOTE_URI =
            URI.create("https://jastodon.test/users/yue/statuses/ffffffff-3f1d-4b8e-9a6c-2d5f8e1b0a93");
    private static final URI REMOTE_NOTE_URI =
            URI.create("https://remote.test/users/yue/statuses/7c0e4a52-3f1d-4b8e-9a6c-2d5f8e1b0a93");
    private static final URI ALICE = URI.create("https://remote.test/users/alice");
    private static final Instant PUBLISHED = Instant.parse("2026-10-07T09:00:00Z");
    private static final Clock CLOCK =
            Clock.fixed(Instant.parse("2026-10-07T10:00:00.123456789Z"), ZoneOffset.UTC);

    @Autowired
    private NoteRepository noteRepository;

    @Autowired
    private LikeRepository likeRepository;

    @Autowired
    private FederationProperties federationProperties;

    @Autowired
    private JdbcClient jdbcClient;

    private NoteLikes noteLikes;

    @BeforeEach
    void setUp() {
        jdbcClient.sql("DELETE FROM likes").update();
        jdbcClient.sql("DELETE FROM notes").update();
        noteRepository.save(new Note(NOTE_ID, "my note", PUBLISHED));
        noteLikes = new NoteLikes(noteRepository, likeRepository, federationProperties, CLOCK);
    }

    @Test
    void likeStoresALikeOfMyNote() {
        boolean liked = noteLikes.like(ALICE, NOTE_URI);

        assertThat(liked).isTrue();
        assertThat(likedAt(NOTE_ID, ALICE)).contains(Instant.parse("2026-10-07T10:00:00.123456Z"));
    }

    @Test
    void likeReturnsFalseWhenAlreadyLiked() {
        noteLikes.like(ALICE, NOTE_URI);

        boolean likedAgain = noteLikes.like(ALICE, NOTE_URI);

        assertThat(likedAgain).isFalse();
        assertThat(countLikes()).isEqualTo(1);
    }

    @Test
    void likeIgnoresAUrlThatIsNotMyNote() {
        boolean liked = noteLikes.like(ALICE, REMOTE_NOTE_URI);

        assertThat(liked).isFalse();
        assertThat(countLikes()).isZero();
    }

    @Test
    void likeIgnoresAnUnknownNote() {
        boolean liked = noteLikes.like(ALICE, UNKNOWN_NOTE_URI);

        assertThat(liked).isFalse();
        assertThat(countLikes()).isZero();
    }

    @Test
    void unlikeRemovesTheLike() {
        noteLikes.like(ALICE, NOTE_URI);

        boolean unliked = noteLikes.unlike(ALICE, NOTE_URI);

        assertThat(unliked).isTrue();
        assertThat(countLikes()).isZero();
    }

    @Test
    void unlikeReturnsFalseWhenNotLiked() {
        boolean unliked = noteLikes.unlike(ALICE, NOTE_URI);

        assertThat(unliked).isFalse();
    }

    @Test
    void unlikeIgnoresAUrlThatIsNotMyNote() {
        noteLikes.like(ALICE, NOTE_URI);

        boolean unliked = noteLikes.unlike(ALICE, REMOTE_NOTE_URI);

        assertThat(unliked).isFalse();
        assertThat(countLikes()).isEqualTo(1);
    }

    private long countLikes() {
        return jdbcClient.sql("SELECT COUNT(*) FROM likes")
                .query(long.class)
                .single();
    }

    private Optional<Instant> likedAt(UUID noteId, URI actorId) {
        return jdbcClient.sql("SELECT liked_at FROM likes WHERE note_id = :noteId AND actor_id = :actorId")
                .param("noteId", noteId)
                .param("actorId", actorId.toString())
                .query((rs, rowNum) -> rs.getObject("liked_at", OffsetDateTime.class).toInstant())
                .optional();
    }
}

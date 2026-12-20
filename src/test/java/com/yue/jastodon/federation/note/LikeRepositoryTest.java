package com.yue.jastodon.federation.note;

import com.yue.jastodon.AbstractIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.net.URI;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
class LikeRepositoryTest extends AbstractIntegrationTest {

    private static final UUID NOTE_ID = UUID.fromString("7c0e4a52-3f1d-4b8e-9a6c-2d5f8e1b0a93");
    private static final UUID OTHER_NOTE_ID = UUID.fromString("b41f6d27-8e3a-4c90-b5d2-6a9e0f7c3e18");
    private static final UUID UNSAVED_NOTE_ID = UUID.fromString("ffffffff-8e3a-4c90-b5d2-6a9e0f7c3e18");
    private static final URI ALICE = URI.create("https://remote.test/users/alice");
    private static final URI BOB = URI.create("https://remote.test/users/bob");
    private static final Instant LIKED_AT = Instant.parse("2026-10-07T10:00:00Z");
    private static final Instant LATER = Instant.parse("2026-10-07T11:00:00Z");

    @Autowired
    private LikeRepository likeRepository;

    @Autowired
    private NoteRepository noteRepository;

    @Autowired
    private JdbcClient jdbcClient;

    @BeforeEach
    void setUp() {
        jdbcClient.sql("DELETE FROM likes").update();
        jdbcClient.sql("DELETE FROM notes").update();
        noteRepository.save(new Note(NOTE_ID, "first note", LIKED_AT));
        noteRepository.save(new Note(OTHER_NOTE_ID, "second note", LATER));
    }

    @Test
    void savesALike() {
        boolean saved = likeRepository.save(NOTE_ID, ALICE, LIKED_AT);

        assertThat(saved).isTrue();
        assertThat(likedAt(NOTE_ID, ALICE)).contains(LIKED_AT);
    }

    @Test
    void savingTheSameLikeAgainKeepsTheFirst() {
        boolean firstSaved = likeRepository.save(NOTE_ID, ALICE, LIKED_AT);
        boolean secondSaved = likeRepository.save(NOTE_ID, ALICE, LATER);

        assertThat(secondSaved).isFalse();
        assertThat(countLikes()).isEqualTo(1);
        assertThat(likedAt(NOTE_ID, ALICE)).contains(LIKED_AT);
    }

    @Test
    void keepsLikesOfDifferentActorsOnTheSameNote() {
        boolean aliceLiked = likeRepository.save(NOTE_ID, ALICE, LIKED_AT);
        boolean bobLiked = likeRepository.save(NOTE_ID, BOB, LATER);

        assertThat(aliceLiked).isTrue();
        assertThat(bobLiked).isTrue();
        assertThat(countLikes()).isEqualTo(2);
    }

    @Test
    void keepsLikesOfTheSameActorOnDifferentNotes() {
        boolean firstSaved = likeRepository.save(NOTE_ID, ALICE, LIKED_AT);
        boolean secondSaved = likeRepository.save(OTHER_NOTE_ID, ALICE, LATER);

        assertThat(firstSaved).isTrue();
        assertThat(secondSaved).isTrue();
        assertThat(countLikes()).isEqualTo(2);
    }

    @Test
    void rejectsALikeOfAnUnknownNote() {
        assertThatThrownBy(() -> likeRepository.save(UNSAVED_NOTE_ID, ALICE, LIKED_AT))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("likes_note_id_fkey");
    }

    @Test
    void removesTheLike() {
        boolean saved = likeRepository.save(NOTE_ID, ALICE, LIKED_AT);

        assertThat(saved).isTrue();

        likeRepository.remove(NOTE_ID, ALICE);

        assertThat(countLikes()).isEqualTo(0);
    }

    @Test
    void removesNothingForAnotherActor() {
        likeRepository.save(NOTE_ID, ALICE, LIKED_AT);
        boolean deleted = likeRepository.remove(NOTE_ID, BOB);

        assertThat(deleted).isFalse();
        assertThat(likedAt(NOTE_ID, ALICE)).contains(LIKED_AT);
    }

    @Test
    void removesNothingForAnotherNote() {
        likeRepository.save(NOTE_ID, ALICE, LIKED_AT);
        boolean deleted = likeRepository.remove(OTHER_NOTE_ID, ALICE);

        assertThat(deleted).isFalse();
        assertThat(likedAt(NOTE_ID, ALICE)).contains(LIKED_AT);
    }

    @Test
    void removesALikeOnlyOnce() {
        likeRepository.save(NOTE_ID, ALICE, LIKED_AT);
        boolean firstDeleted = likeRepository.remove(NOTE_ID, ALICE);
        assertThat(firstDeleted).isTrue();

        boolean secondDeleted = likeRepository.remove(NOTE_ID, ALICE);
        assertThat(secondDeleted).isFalse();
    }

    @Test
    void countsTheLikesOfEachNote() {
        likeRepository.save(NOTE_ID, ALICE, LIKED_AT);
        likeRepository.save(NOTE_ID, BOB, LIKED_AT);
        likeRepository.save(OTHER_NOTE_ID, ALICE, LIKED_AT);

        Map<UUID, Long> counts = likeRepository.countByNoteIds(List.of(NOTE_ID, OTHER_NOTE_ID));

        assertThat(counts).isEqualTo(Map.of(NOTE_ID, 2L, OTHER_NOTE_ID, 1L));
    }

    @Test
    void leavesOutANoteWithoutLikes() {
        likeRepository.save(NOTE_ID, ALICE, LIKED_AT);

        Map<UUID, Long> counts = likeRepository.countByNoteIds(List.of(NOTE_ID, OTHER_NOTE_ID));

        assertThat(counts).isEqualTo(Map.of(NOTE_ID, 1L));
    }

    @Test
    void countsOnlyTheGivenNotes() {
        likeRepository.save(NOTE_ID, ALICE, LIKED_AT);
        likeRepository.save(OTHER_NOTE_ID, ALICE, LIKED_AT);

        Map<UUID, Long> counts = likeRepository.countByNoteIds(List.of(NOTE_ID));

        assertThat(counts).isEqualTo(Map.of(NOTE_ID, 1L));
    }

    @Test
    void countsNothingForNoNotes() {
        likeRepository.save(NOTE_ID, ALICE, LIKED_AT);

        Map<UUID, Long> counts = likeRepository.countByNoteIds(List.of());

        assertThat(counts).isEmpty();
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

package com.yue.jastodon.federation.note;

import com.yue.jastodon.federation.FederationProperties;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Component
public class NoteLikes {

    private final NoteRepository noteRepository;
    private final LikeRepository likeRepository;
    private final FederationProperties federationProperties;
    private final Clock clock;

    NoteLikes(NoteRepository noteRepository, LikeRepository likeRepository,
              FederationProperties federationProperties, Clock clock) {
        this.noteRepository = noteRepository;
        this.likeRepository = likeRepository;
        this.federationProperties = federationProperties;
        this.clock = clock;
    }

    public boolean like(URI actorId, URI noteUri) {
        Optional<UUID> noteId = federationProperties.noteUuid(noteUri);
        if (noteId.isEmpty()) {
            return false;
        }
        if (noteRepository.findById(noteId.get()).isEmpty()) {
            return false;
        }
        return likeRepository.save(noteId.get(), actorId, clock.instant().truncatedTo(ChronoUnit.MICROS));
    }

    public boolean unlike(URI actorId, URI noteUri) {
        Optional<UUID> noteId = federationProperties.noteUuid(noteUri);
        if (noteId.isEmpty()) {
            return false;
        }
        return likeRepository.remove(noteId.get(), actorId);
    }

    public Map<UUID, Long> countsFor(Collection<UUID> noteIds) {
        return likeRepository.countByNoteIds(noteIds);
    }
}

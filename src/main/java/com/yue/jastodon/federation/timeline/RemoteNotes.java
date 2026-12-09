package com.yue.jastodon.federation.timeline;

import org.springframework.stereotype.Component;
import org.springframework.util.IdGenerator;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

@Component
public class RemoteNotes {

    private static final Duration MAX_FUTURE = Duration.ofHours(1);

    private final RemoteNoteRepository remoteNoteRepository;
    private final IdGenerator idGenerator;
    private final Clock clock;

    RemoteNotes(RemoteNoteRepository remoteNoteRepository, IdGenerator idGenerator, Clock clock) {
        this.remoteNoteRepository = remoteNoteRepository;
        this.idGenerator = idGenerator;
        this.clock = clock;
    }

    public boolean receive(long remoteAccountId, IncomingNote note) {
        Instant receivedAt = clock.instant().truncatedTo(ChronoUnit.MICROS);
        return remoteNoteRepository.save(new RemoteNote(
                idGenerator.generateId(),
                remoteAccountId,
                note.uri(),
                httpsUrlOnTheHost(note.uri(), note.url()),
                summaryOrNull(note.summary()),
                note.untrustedHtml(),
                checkedPublished(note.published(), receivedAt),
                receivedAt));
    }

    public void delete(URI actorId, URI uri) {
        remoteNoteRepository.delete(actorId, uri);
    }

    private static URI httpsUrlOnTheHost(URI uri, URI url) {
        if (url == null || !"https".equalsIgnoreCase(url.getScheme()) || url.getHost() == null) {
            return null;
        }
        return url.getHost().equalsIgnoreCase(uri.getHost()) ? url : null;
    }

    private static String summaryOrNull(String summary) {
        return summary == null || summary.isBlank() ? null : summary;
    }

    private static Instant checkedPublished(Instant published, Instant receivedAt) {
        if (published == null) {
            return receivedAt;
        }
        Instant truncated = published.truncatedTo(ChronoUnit.MICROS);
        return truncated.isAfter(receivedAt.plus(MAX_FUTURE)) ? receivedAt : truncated;
    }
}

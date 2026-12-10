package com.yue.jastodon.federation.timeline;

import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.IdGenerator;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

@Component
public class RemoteNotes {

    private static final Duration MAX_FUTURE = Duration.ofHours(1);

    private final RemoteNoteRepository remoteNoteRepository;
    private final TombstoneRepository tombstoneRepository;
    private final IdGenerator idGenerator;
    private final Clock clock;
    private final TransactionTemplate transactionTemplate;

    RemoteNotes(RemoteNoteRepository remoteNoteRepository,
                TombstoneRepository tombstoneRepository,
                IdGenerator idGenerator,
                Clock clock,
                TransactionTemplate transactionTemplate) {
        this.remoteNoteRepository = remoteNoteRepository;
        this.tombstoneRepository = tombstoneRepository;
        this.idGenerator = idGenerator;
        this.clock = clock;
        this.transactionTemplate = transactionTemplate;
    }

    public ReceiveResult receive(long remoteAccountId, IncomingNote note) {
        return transactionTemplate.execute(status -> {
            remoteNoteRepository.lockAuthor(remoteAccountId);
            if (tombstoneRepository.exists(remoteAccountId, note.uri())) {
                return ReceiveResult.DELETED;
            }
            Instant receivedAt = clock.instant().truncatedTo(ChronoUnit.MICROS);
            boolean saved = remoteNoteRepository.save(new RemoteNote(
                    idGenerator.generateId(),
                    remoteAccountId,
                    note.uri(),
                    httpsUrlOnTheHost(note.uri(), note.url()),
                    summaryOrNull(note.summary()),
                    note.untrustedHtml(),
                    checkedPublished(note.published(), receivedAt),
                    receivedAt));
            return saved ? ReceiveResult.STORED : ReceiveResult.ALREADY_STORED;
        });
    }

    public void delete(URI actorId, URI uri) {
        transactionTemplate.executeWithoutResult(status -> {
            Optional<Long> authorId = remoteNoteRepository.lockAuthor(actorId);
            if (authorId.isEmpty()) {
                return;
            }
            if (!uri.equals(actorId) && sameHost(actorId, uri)) {
                tombstoneRepository.save(authorId.get(), uri, clock.instant().truncatedTo(ChronoUnit.MICROS));
            }
            remoteNoteRepository.delete(actorId, uri);
        });
    }

    private static boolean sameHost(URI actorId, URI uri) {
        return actorId.getHost() != null && actorId.getHost().equalsIgnoreCase(uri.getHost());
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

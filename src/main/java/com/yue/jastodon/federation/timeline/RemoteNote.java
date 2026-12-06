package com.yue.jastodon.federation.timeline;

import java.net.URI;
import java.time.Instant;
import java.util.UUID;

record RemoteNote(UUID id,
                  long remoteAccountId,
                  URI uri,
                  URI url,
                  String summary,
                  String untrustedHtml,
                  Instant publishAt,
                  Instant receivedAt) {
}

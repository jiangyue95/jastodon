package com.yue.jastodon.federation.timeline;

import com.yue.jastodon.federation.note.NoteCursor;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

record HomeTimelinePage(
        List<HomeTimelineEntry> entries,
        Optional<NoteCursor> next,
        Map<UUID, Long> likeCounts) {
}

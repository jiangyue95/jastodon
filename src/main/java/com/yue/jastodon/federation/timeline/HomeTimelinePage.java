package com.yue.jastodon.federation.timeline;

import com.yue.jastodon.federation.note.NoteCursor;

import java.util.List;
import java.util.Optional;

record HomeTimelinePage(List<HomeTimelineEntry> entries, Optional<NoteCursor> next) {
}

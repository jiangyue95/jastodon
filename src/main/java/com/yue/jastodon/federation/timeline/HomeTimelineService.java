package com.yue.jastodon.federation.timeline;

import com.yue.jastodon.federation.note.NoteCursor;
import com.yue.jastodon.federation.note.NoteLikes;
import com.yue.jastodon.federation.timeline.HomeTimelineEntry.LocalEntry;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
class HomeTimelineService {

    private static final int PAGE_SIZE = 20;

    private final NoteLikes noteLikes;

    private final HomeTimelineRepository homeTimelineRepository;

    HomeTimelineService(HomeTimelineRepository homeTimelineRepository, NoteLikes noteLikes) {
        this.homeTimelineRepository = homeTimelineRepository;
        this.noteLikes = noteLikes;
    }

    HomeTimelinePage firstPage() {
        return toPage(homeTimelineRepository.findFirstPage(PAGE_SIZE + 1));
    }

    HomeTimelinePage pageAfter(NoteCursor cursor) {
        return toPage(homeTimelineRepository.findPageAfter(cursor, PAGE_SIZE + 1));
    }

    private HomeTimelinePage toPage(List<HomeTimelineEntry> fetched) {
        List<HomeTimelineEntry> entries;
        Optional<NoteCursor> next;
        if (fetched.size() <= PAGE_SIZE) {
            entries = fetched;
            next = Optional.empty();
        } else {
            entries = fetched.subList(0, PAGE_SIZE);
            HomeTimelineEntry last = entries.getLast();
            next = Optional.of(new NoteCursor(last.published(), last.id()));
        }
        List<UUID> localIds = entries.stream()
                .filter(entry -> entry instanceof LocalEntry)
                .map(HomeTimelineEntry::id)
                .toList();
        Map<UUID, Long> likeCounts = noteLikes.countsFor(localIds);
        return new HomeTimelinePage(entries, next, likeCounts);
    }
}

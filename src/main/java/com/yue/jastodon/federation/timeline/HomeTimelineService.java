package com.yue.jastodon.federation.timeline;

import com.yue.jastodon.federation.note.NoteCursor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

@Service
class HomeTimelineService {

    private static final int PAGE_SIZE = 20;

    private final HomeTimelineRepository homeTimelineRepository;

    HomeTimelineService(HomeTimelineRepository homeTimelineRepository) {
        this.homeTimelineRepository = homeTimelineRepository;
    }

    HomeTimelinePage firstPage() {
        return toPage(homeTimelineRepository.findFirstPage(PAGE_SIZE + 1));
    }

    HomeTimelinePage pageAfter(NoteCursor cursor) {
        return toPage(homeTimelineRepository.findPageAfter(cursor, PAGE_SIZE + 1));
    }

    private static HomeTimelinePage toPage(List<HomeTimelineEntry> fetched) {
        if (fetched.size() <= PAGE_SIZE) {
            return new HomeTimelinePage(fetched, Optional.empty());
        }
        List<HomeTimelineEntry> entries = fetched.subList(0, PAGE_SIZE);
        HomeTimelineEntry last = entries.getLast();
        return new HomeTimelinePage(entries, Optional.of(new NoteCursor(last.published(), last.id())));
    }
}

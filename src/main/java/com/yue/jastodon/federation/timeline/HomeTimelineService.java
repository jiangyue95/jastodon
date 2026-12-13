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
        return new HomeTimelinePage(List.of(), Optional.empty());
    }

    HomeTimelinePage pageAfter(NoteCursor cursor) {
        return new HomeTimelinePage(List.of(), Optional.empty());
    }
}

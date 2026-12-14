package com.yue.jastodon.federation.timeline;

import com.yue.jastodon.federation.FederationProperties;
import com.yue.jastodon.federation.note.NoteContentRenderer;
import com.yue.jastodon.federation.note.NoteCursor;
import com.yue.jastodon.federation.profile.Avatars;
import com.yue.jastodon.federation.timeline.HomeTimelineResponse.AuthorResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Optional;

@RestController
class HomeTimelineController {

    private final HomeTimelineService homeTimelineService;
    private final FederationProperties federationProperties;
    private final Avatars avatars;

    HomeTimelineController(
            HomeTimelineService homeTimelineService,
            FederationProperties federationProperties,
            Avatars avatars) {
        this.homeTimelineService = homeTimelineService;
        this.federationProperties = federationProperties;
        this.avatars = avatars;
    }

    @GetMapping("/timelines/home")
    ResponseEntity<HomeTimelineResponse> show(@RequestParam(required = false) String cursor) {
        if (cursor == null) {
            return ResponseEntity.ok(HomeTimelineResponse.of(homeTimelineService.firstPage(), ownAuthor()));
        }

        Optional<NoteCursor> decoded = NoteCursor.decode(cursor);
        if (decoded.isEmpty()) {
            return ResponseEntity.badRequest().build();
        }
        return ResponseEntity.ok(HomeTimelineResponse.of(homeTimelineService.pageAfter(decoded.get()), ownAuthor()));
    }

    private AuthorResponse ownAuthor() {
        String username = federationProperties.username();
        return new AuthorResponse(
                federationProperties.acct(),
                username,
                avatars.currentUrl(username).orElse(null));
    }
}

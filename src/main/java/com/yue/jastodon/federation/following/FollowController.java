package com.yue.jastodon.federation.following;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;
import java.util.Optional;

@RestController
class FollowController {

    private final FollowService followService;

    FollowController(FollowService followService) {
        this.followService = followService;
    }

    @PutMapping("/following/{accountId}")
    ResponseEntity<FollowResponse> follow(@PathVariable long accountId) {
        Optional<FollowResult> result = followService.follow(accountId);
        if (result.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        Follow follow = result.get().follow();
        FollowResponse body = new FollowResponse(follow.remoteAccountId(), follow.state());
        if (result.get().created()) {
            return ResponseEntity.status(HttpStatus.CREATED).body(body);
        }
        return ResponseEntity.ok(body);
    }

    @DeleteMapping("/following/{accountId}")
    ResponseEntity<Void> unfollow(@PathVariable long accountId) {
        return switch (followService.unfollow(accountId)) {
            case UNKNOWN_ACCOUNT -> ResponseEntity.notFound().build();
            case NOT_FOLLOWING, UNFOLLOWED -> ResponseEntity.noContent().build();
        };
    }

    @GetMapping("/following")
    ResponseEntity<FollowingResponse> list(@RequestParam(required = false) String cursor) {
        if (cursor == null) {
            return ResponseEntity.ok(FollowingResponse.of(followService.firstFollowingPage()));
        }
        long followId;
        try {
            followId = Long.parseLong(cursor);
        } catch (NumberFormatException e) {
            return ResponseEntity.badRequest().build();
        }
        return ResponseEntity.ok(FollowingResponse.of(followService.followingPageAfter(followId)));
    }

    record FollowResponse(long accountId, FollowState state) {
    }

    record FollowingResponse(List<Item> following, String next) {
        static FollowingResponse of(FollowingPage page) {
            return new FollowingResponse(
                    page.following().stream().map(Item::of).toList(),
                    page.next().map(String::valueOf).orElse(null));
        }
    }

    record Item(AccountResponse account, FollowState state) {
        static Item of(FollowedAccount followed) {
            RemoteAccount account = followed.account();
            return new Item(
                    new AccountResponse(
                            account.id(),
                            account.acct(),
                            account.name(),
                            account.avatarUrl()),
                    followed.state());
        }
    }

    record AccountResponse(long id, String acct, String name, URI avatarUrl) {
    }
}

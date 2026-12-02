package com.yue.jastodon.federation.following;

import com.yue.jastodon.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oauth2Login;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class FollowControllerTest extends AbstractIntegrationTest {

    private static final URI FOLLOW_ID = URI.create("https://jastodon.test/users/yue#follows/2ba78572-9429-4cd3-ab4a-bd82f9a5659b");
    private static final Instant REQUESTED = Instant.parse("2026-10-07T10:00:00Z");
    private static final Instant ACCEPTED = Instant.parse("2026-10-07T10:05:00Z");
    private static final URI ALICE = URI.create("https://mastodon.example/users/alice");
    private static final URI ALICE_INBOX = URI.create("https://mastodon.example/users/alice/inbox");
    private static final URI ALICE_AVATAR = URI.create("https://files.mastodon.example/avatar/alice.png");
    private static final URI BOB = URI.create("https://mastodon.example/users/bob");
    private static final URI BOB_INBOX = URI.create("https://mastodon.example/users/bob/inbox");
    private static final Instant FETCHED = Instant.parse("2026-10-07T09:00:00Z");
    private static final FollowedAccount ALICE_FOLLOWED = new FollowedAccount(
            16,
            FollowState.ACCEPTED,
            new RemoteAccount(
                    42, ALICE, "alice@mastodon.example", ALICE_INBOX, "Alice", ALICE_AVATAR, FETCHED));
    private static final FollowedAccount BOB_FOLLOWED = new FollowedAccount(
            15,
            FollowState.PENDING,
            new RemoteAccount(43, BOB, "bob@mastodon.example", BOB_INBOX, null, null, FETCHED));

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JsonMapper jsonMapper;

    @MockitoBean
    FollowService followService;

    @Test
    void followsAnAccount() throws Exception {
        when(followService.follow(42)).thenReturn(Optional.of(new FollowResult(
                new Follow(7, 42, FOLLOW_ID, FollowState.PENDING, REQUESTED, null),
                true)));

        String body = mockMvc.perform(put("/following/42")
                        .with(oauth2Login())
                        .with(csrf()))
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andReturn()
                .getResponse()
                .getContentAsString();

        assertThat(jsonMapper.readTree(body)).isEqualTo(jsonMapper.readTree("""
                {
                  "accountId": 42,
                  "state": "PENDING"
                }
                """));
    }

    @Test
    void answersOkWhenTheAccountIsAlreadyFollowed() throws Exception {
        when(followService.follow(42)).thenReturn(Optional.of(new FollowResult(
                new Follow(7, 42, FOLLOW_ID, FollowState.ACCEPTED, REQUESTED, ACCEPTED),
                false)));

        String body = mockMvc.perform(put("/following/42")
                        .with(oauth2Login())
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andReturn()
                .getResponse()
                .getContentAsString();

        assertThat(jsonMapper.readTree(body)).isEqualTo(jsonMapper.readTree("""
                {
                  "accountId": 42,
                  "state": "ACCEPTED"
                }
                """));
    }

    @Test
    void answersNotFoundForAnUnknownAccount() throws Exception {
        when(followService.follow(42)).thenReturn(Optional.empty());

        mockMvc.perform(put("/following/42")
                        .with(oauth2Login())
                        .with(csrf()))
                .andExpect(status().isNotFound())
                .andExpect(content().string(""));

        verify(followService).follow(42);
    }

    @Test
    void rejectsANonNumericId() throws Exception {
        mockMvc.perform(put("/following/abc")
                        .with(oauth2Login())
                        .with(csrf()))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(followService);
    }

    @Test
    void answersUnauthorizedToAnAnonymousRequestWithACsrfToken() throws Exception {
        mockMvc.perform(put("/following/42")
                        .with(csrf()))
                .andExpect(status().isUnauthorized())
                .andExpect(content().string(""));

        verifyNoInteractions(followService);
    }

    @Test
    void rejectsALoggedInRequestWithoutACsrfToken() throws Exception {
        mockMvc.perform(put("/following/42")
                        .with(oauth2Login()))
                .andExpect(status().isForbidden());

        verifyNoInteractions(followService);;
    }

    @Test
    void unfollowsAnAccount() throws Exception {
        when(followService.unfollow(42)).thenReturn(UnfollowResult.UNFOLLOWED);

        mockMvc.perform(delete("/following/42")
                        .with(oauth2Login())
                        .with(csrf()))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));

        verify(followService).unfollow(42);
    }

    @Test
    void answersNoContentWhenTheAccountIsNotFollowed() throws Exception {
        when(followService.unfollow(42)).thenReturn(UnfollowResult.NOT_FOLLOWING);

        mockMvc.perform(delete("/following/42")
                        .with(oauth2Login())
                        .with(csrf()))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));

        verify(followService).unfollow(42);
    }

    @Test
    void answersNotFoundWhenUnfollowingAnUnknownAccount() throws Exception {
        when(followService.unfollow(42)).thenReturn(UnfollowResult.UNKNOWN_ACCOUNT);

        mockMvc.perform(delete("/following/42")
                        .with(oauth2Login())
                        .with(csrf()))
                .andExpect(status().isNotFound())
                .andExpect(content().string(""));

        verify(followService).unfollow(42);
    }

    @Test
    void answersUnauthorizedToAnAnonymousUnfollowWithACsrfToken() throws Exception {
        mockMvc.perform(delete("/following/42")
                        .with(csrf()))
                .andExpect(status().isUnauthorized())
                .andExpect(content().string(""));

        verifyNoInteractions(followService);
    }

    @Test
    void rejectsALoggedInUnfollowWithoutACsrfToken() throws Exception {
        mockMvc.perform(delete("/following/42")
                        .with(oauth2Login()))
                .andExpect(status().isForbidden());

        verifyNoInteractions(followService);
    }

    @Test
    void listsTheFollowedAccounts() throws Exception {
        when(followService.firstFollowingPage()).thenReturn(
                new FollowingPage(List.of(ALICE_FOLLOWED, BOB_FOLLOWED), Optional.empty()));

        String body = mockMvc.perform(get("/following")
                        .with(oauth2Login()))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andReturn()
                .getResponse()
                .getContentAsString();

        assertThat(jsonMapper.readTree(body)).isEqualTo(jsonMapper.readTree("""
                {
                  "following": [
                    {
                      "account": {
                        "id": 42,
                        "acct": "alice@mastodon.example",
                        "name": "Alice",
                        "avatarUrl": "https://files.mastodon.example/avatar/alice.png",
                      },
                      "state": "ACCEPTED"
                    },
                    {
                      "account": {
                        "id": 43,
                        "acct": "bob@mastodon.example",
                        "name": null,
                        "avatarUrl": null,
                      },
                      "state": "PENDING"
                    }
                  ],
                  "next": null
                }
                """));
    }

    @Test
    void servesTheNextCursorAsAString() throws Exception {
        when(followService.firstFollowingPage())
                .thenReturn(new FollowingPage(List.of(ALICE_FOLLOWED), Optional.of(16L)));

        String body = mockMvc.perform(get("/following")
                        .with(oauth2Login()))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();

        assertThat(jsonMapper.readTree(body).get("next")).isEqualTo(jsonMapper.readTree("\"16\""));
    }

    @Test
    void listsThePageAfterTheCursor() throws Exception {
        when(followService.followingPageAfter(16))
                .thenReturn(new FollowingPage(List.of(BOB_FOLLOWED), Optional.empty()));

        String body = mockMvc.perform(get("/following")
                        .param("cursor", "16")
                        .with(oauth2Login()))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();

        assertThat(jsonMapper.readTree(body)).isEqualTo(jsonMapper.readTree("""
                {
                  "following": [
                    {
                      "account": {
                        "id": 43,
                        "acct": "bob@mastodon.example",
                        "name": null,
                        "avatarUrl": null
                      },
                      "state": "PENDING"
                    }
                  ],
                  "next": null
                }
                """));
    }

    @Test
    void rejectsACursorThatIsNotANumber() throws Exception {
        mockMvc.perform(get("/following")
                        .param("cursor", "abc")
                        .with(oauth2Login()))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(""));

        verifyNoInteractions(followService);
    }

    @Test
    void answersUnauthorizedToAnAnonymousListRequest() throws Exception {
        mockMvc.perform(get("/following"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().string(""));

        verifyNoInteractions(followService);
    }
}

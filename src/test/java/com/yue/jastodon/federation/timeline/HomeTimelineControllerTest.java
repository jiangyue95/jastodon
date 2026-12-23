package com.yue.jastodon.federation.timeline;

import com.yue.jastodon.AbstractIntegrationTest;
import com.yue.jastodon.federation.note.NoteCursor;
import com.yue.jastodon.federation.profile.Avatars;
import com.yue.jastodon.federation.timeline.HomeTimelineEntry.LocalEntry;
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
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oauth2Login;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class HomeTimelineControllerTest extends AbstractIntegrationTest {

    private static final UUID LOCAL_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final Instant T10 = Instant.parse("2026-10-07T10:00:00Z");
    private static final String CURSOR = "MjAyNi0xMC0wN1QxMDowMDowMFp8MTExMTExMTEtMTExMS00MTExLTgxMTEtMTExMTExMTExMTEx";
    private static final URI MY_AVATAR = URI.create("https://media.jastodon.test/avatars/me.png");

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JsonMapper jsonMapper;

    @MockitoBean
    HomeTimelineService homeTimelineService;

    @MockitoBean
    Avatars avatars;

    @Test
    void servesTheFirstPageWithMeAsTheAuthorOfMyNotes() throws Exception {
        when(homeTimelineService.firstPage()).thenReturn(new HomeTimelinePage(
                List.of(new LocalEntry(LOCAL_ID, "hello", T10)),
                Optional.of(new NoteCursor(T10, LOCAL_ID)),
                Map.of(LOCAL_ID, 3L)));
        when(avatars.currentUrl("yue")).thenReturn(Optional.of(MY_AVATAR));

        String body = mockMvc.perform(get("/timelines/home")
                        .with(oauth2Login()))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andReturn()
                .getResponse()
                .getContentAsString();

        assertThat(jsonMapper.readTree(body)).isEqualTo(jsonMapper.readTree("""
                {
                  "items": [
                    {
                      "id": "11111111-1111-4111-8111-111111111111",
                      "content": "<p>hello</p>",
                      "summary": null,
                      "published": "2026-10-07T10:00:00Z",
                      "url": null,
                      "likeCount": 3,
                      "author": {
                        "acct": "yue@jastodon.test",
                        "name": "yue",
                        "avatarUrl": "https://media.jastodon.test/avatars/me.png"
                      }
                    }
                  ],
                  "next": "MjAyNi0xMC0wN1QxMDowMDowMFp8MTExMTExMTEtMTExMS00MTExLTgxMTEtMTExMTExMTExMTEx"
                }
                """));
    }

    @Test
    void servesNoAvatarWhenNoneIsStored() throws Exception {
        when(homeTimelineService.firstPage()).thenReturn(new HomeTimelinePage(
                List.of(new LocalEntry(LOCAL_ID, "hello", T10)),
                Optional.empty(),
                Map.of()));

        String body = mockMvc.perform(get("/timelines/home")
                        .with(oauth2Login()))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();

        assertThat(jsonMapper.readTree(body).get("items").get(0).get("author")).isEqualTo(jsonMapper.readTree("""
                {
                  "acct": "yue@jastodon.test",
                  "name": "yue",
                  "avatarUrl": null
                }
                """));
    }

    @Test
    void passesTheCursorToTheService() throws Exception {
        when(homeTimelineService.pageAfter(new NoteCursor(T10, LOCAL_ID)))
                .thenReturn(new HomeTimelinePage(List.of(), Optional.empty(), Map.of()));

        mockMvc.perform(get("/timelines/home")
                        .param("cursor", CURSOR)
                        .with(oauth2Login()))
                .andExpect(status().isOk());

        verify(homeTimelineService).pageAfter(new NoteCursor(T10, LOCAL_ID));
    }

    @Test
    void rejectsAMalformedCursor() throws Exception {
        mockMvc.perform(get("/timelines/home")
                        .param("cursor", "!!!")
                        .with(oauth2Login()))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(""));

        verifyNoInteractions(homeTimelineService);
    }

    @Test
    void answersUnauthorizedToAnAnonymousRequest() throws Exception {
        mockMvc.perform(get("/timelines/home"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().string(""));

        verifyNoInteractions(homeTimelineService);
    }
}

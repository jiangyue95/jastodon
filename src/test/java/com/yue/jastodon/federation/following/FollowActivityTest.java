package com.yue.jastodon.federation.following;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class FollowActivityTest {

    private static final URI YUE = URI.create("https://jastodon.test/users/yue");
    private static final URI ALICE = URI.create("https://remote.test/users/alice");
    private static final UUID FOLLOW_UUID = UUID.fromString("0bbb2b13-e276-4929-90f8-7004fa3d6fe6");
    private static final URI STORED_FOLLOW_ID =
            URI.create("https://jastodon.test/users/yue#follows/4c7e9d21-5a3b-4f8e-b6d0-1e2f3a4b5c6d");

    @Test
    void serialisesLikeMastodonFollow() {
        JsonMapper jsonMapper = JsonMapper.builder().build();

        String json = jsonMapper.writeValueAsString(FollowActivity.of(YUE, FOLLOW_UUID, ALICE));

        assertThat(jsonMapper.readTree(json)).isEqualTo(jsonMapper.readTree("""
                {
                  "@context": "https://www.w3.org/ns/activitystreams",
                  "id": "https://jastodon.test/users/yue#follows/0bbb2b13-e276-4929-90f8-7004fa3d6fe6",
                  "type": "Follow",
                  "actor": "https://jastodon.test/users/yue",
                  "object": "https://remote.test/users/alice"
                }
                """));
    }

    @Test
    void withIdKeepsTheGivenId() {
        JsonMapper jsonMapper = JsonMapper.builder().build();

        String json = jsonMapper.writeValueAsString(FollowActivity.withId(STORED_FOLLOW_ID, YUE, ALICE));

        assertThat(jsonMapper.readTree(json)).isEqualTo(jsonMapper.readTree("""
                {
                  "@context": "https://www.w3.org/ns/activitystreams",
                  "id": "https://jastodon.test/users/yue#follows/4c7e9d21-5a3b-4f8e-b6d0-1e2f3a4b5c6d",
                  "type": "Follow",
                  "actor": "https://jastodon.test/users/yue",
                  "object": "https://remote.test/users/alice"
                }
                """));
    }

    @Test
    void embeddedFormOmitsTheContext() {
        JsonMapper jsonMapper = JsonMapper.builder().build();

        String json = jsonMapper.writeValueAsString(FollowActivity.of(YUE, FOLLOW_UUID, ALICE).withoutContext());

        assertThat(jsonMapper.readTree(json)).isEqualTo(jsonMapper.readTree("""
                {
                  "id": "https://jastodon.test/users/yue#follows/0bbb2b13-e276-4929-90f8-7004fa3d6fe6",
                  "type": "Follow",
                  "actor": "https://jastodon.test/users/yue",
                  "object": "https://remote.test/users/alice"
                }
                """));
    }
}

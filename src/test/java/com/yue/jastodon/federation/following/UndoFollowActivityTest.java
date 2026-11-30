package com.yue.jastodon.federation.following;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class UndoFollowActivityTest {

    private static final URI YUE = URI.create("https://jastodon.test/users/yue");
    private static final URI ALICE = URI.create("https://remote.test/users/alice");
    private static final UUID FOLLOW_UUID = UUID.fromString("0bbb2b13-e276-4929-90f8-7004fa3d6fe6");

    @Test
    void serialisesLikeMastodonUndo() {
        JsonMapper jsonMapper = JsonMapper.builder().build();
        FollowActivity follow = FollowActivity.of(YUE, FOLLOW_UUID, ALICE);

        String json = jsonMapper.writeValueAsString(UndoFollowActivity.of(follow));

        assertThat(jsonMapper.readTree(json)).isEqualTo(jsonMapper.readTree("""
                {
                  "@context": "https://www.w3.org/ns/activitystreams",
                  "id": "https://jastodon.test/users/yue#follows/0bbb2b13-e276-4929-90f8-7004fa3d6fe6/undo",
                  "type": "Undo",
                  "actor": "https://jastodon.test/users/yue",
                  "object": {
                    "id": "https://jastodon.test/users/yue#follows/0bbb2b13-e276-4929-90f8-7004fa3d6fe6",
                    "type": "Follow",
                    "actor": "https://jastodon.test/users/yue",
                    "object": "https://remote.test/users/alice"
                  }
                }
                """));
    }

    @Test
    void keepsItsOwnContextWhenTheFollowHasNone() {
        FollowActivity follow = FollowActivity.of(YUE, FOLLOW_UUID, ALICE).withoutContext();

        assertThat(UndoFollowActivity.of(follow).context()).isEqualTo("https://www.w3.org/ns/activitystreams");
    }
}

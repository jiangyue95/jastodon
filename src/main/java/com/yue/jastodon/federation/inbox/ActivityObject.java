package com.yue.jastodon.federation.inbox;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import tools.jackson.databind.JsonNode;

import java.net.URI;

@JsonIgnoreProperties(ignoreUnknown = true)
record ActivityObject(URI id,
                      String type,
                      URI actor,
                      URI object,
                      JsonNode attributedTo,
                      String content,
                      String summary,
                      String published,
                      JsonNode to,
                      JsonNode cc,
                      JsonNode url,
                      JsonNode inReplyTo) {

    ActivityObject(URI id, String type, URI actor, URI object) {
        this(id, type, actor, object,null, null, null, null, null, null,
                null, null);
    }

    static ActivityObject reference(URI id) {
        return new ActivityObject(id, null, null, null);
    }

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    static ActivityObject fromJsonString(String id) {
        return reference(URI.create(id));
    }

    boolean isPublic() {
        return false;
    }

    boolean isAttributedToOtherThan(URI actor) {
        return false;
    }

    URI urlHref() {
        return null;
    }

    boolean isReply() {
        return false;
    }
}

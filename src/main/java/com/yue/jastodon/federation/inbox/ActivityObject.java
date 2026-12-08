package com.yue.jastodon.federation.inbox;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import tools.jackson.databind.JsonNode;

import java.net.URI;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.Set;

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

    private static final Set<String> PUBLIC_COLLECTION = Set.of(
            "https://www.w3.org/ns/activitystreams#Public",
            "as:Public",
            "Public");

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
        return addressesPublic(to) || addressesPublic(cc);
    }

    boolean isAttributedToOtherThan(URI actor) {
        if (attributedTo == null || attributedTo.isNull()) {
            return false;
        }
        if (!attributedTo.isArray()) {
            return !actor.toString().equals(idOf(attributedTo));
        }
        for (JsonNode author : attributedTo.values()) {
            if (!actor.toString().equals(idOf(author))) {
                return true;
            }
        }
        return false;
    }

    URI urlHref() {
        JsonNode first = url != null && url.isArray() ? url.get(0) : url;
        if (first == null) {
            return null;
        }
        JsonNode href = first.isObject() ? first.get("href") : first;
        if (href == null || !href.isString()) {
            return null;
        }
        try {
            return URI.create(href.stringValue());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    boolean isReply() {
        if (inReplyTo == null || inReplyTo.isNull()) {
            return false;
        }
        return !inReplyTo.isString() || !inReplyTo.stringValue().isBlank();
    }

    Instant publishedInstant() {
        if  (published == null) {
            return null;
        }
        try {
            return Instant.parse(published);
        } catch (DateTimeException e) {
            return null;
        }
    }

    private static boolean addressesPublic(JsonNode audience) {
        if (audience == null) {
            return false;
        }
        if (!audience.isArray()) {
            return isPublicCollection(audience);
        }
        for (JsonNode recipient : audience.values()) {
            if (isPublicCollection(recipient)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isPublicCollection(JsonNode recipient) {
        String id = idOf(recipient);
        return id != null && PUBLIC_COLLECTION.contains(id);
    }

    private static String idOf(JsonNode node) {
        JsonNode id = node.isObject() ? node.get("id") : node;
        return id != null && id.isString() ? id.stringValue() : null;
    }
}

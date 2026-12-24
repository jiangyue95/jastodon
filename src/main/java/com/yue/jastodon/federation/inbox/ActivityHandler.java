package com.yue.jastodon.federation.inbox;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Component
public class ActivityHandler {

    private final Map<String, ActivityTypeHandler> handlersByType;

    public ActivityHandler(List<ActivityTypeHandler> handlers) {
        this.handlersByType = handlers.stream()
                .collect(Collectors.toMap(ActivityTypeHandler::type, Function.identity()));
    }

    public void handle(IncomingActivity activity) {
        ActivityTypeHandler handler = handlersByType.get(activity.type());
        if (handler != null) {
            handler.handle(activity);
        }
    }
}

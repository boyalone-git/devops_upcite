package com.solidarite.notifications.controller;

import com.solidarite.notifications.events.BenevoleEventConsumer;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

    private final BenevoleEventConsumer consumer;

    public NotificationController(BenevoleEventConsumer consumer) {
        this.consumer = consumer;
    }

    @GetMapping
    public Map<String, Object> listNotifications() {
        List<String> events = consumer.getReceivedEvents();
        return Map.of(
                "total", events.size(),
                "events", events
        );
    }
}

package com.projet.benevoles;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

@Component
public class BenevoleEventPublisher {

    private final StringRedisTemplate redisTemplate;
    private final String queueName;

    public BenevoleEventPublisher(
            StringRedisTemplate redisTemplate,
            @Value("${app.redis.events-queue:events:benevoles}") String queueName) {
        this.redisTemplate = redisTemplate;
        this.queueName = queueName;
    }

    public void publish(String eventType, Map<String, Object> payload) {
        String dataJson = payload.entrySet().stream()
                .map(e -> "\"" + escape(e.getKey()) + "\":\"" + escape(String.valueOf(e.getValue())) + "\"")
                .collect(Collectors.joining(",", "{", "}"));

        String json = String.format(
                "{\"eventId\":\"%s\",\"timestamp\":\"%s\",\"eventType\":\"%s\",\"data\":%s}",
                UUID.randomUUID(),
                Instant.now(),
                escape(eventType),
                dataJson
        );
        redisTemplate.opsForList().leftPush(queueName, json);
    }

    private String escape(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}

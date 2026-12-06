package com.solidarite.notifications.events;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

@Component
public class BenevoleEventConsumer {

    private static final Logger log = LoggerFactory.getLogger(BenevoleEventConsumer.class);

    private final StringRedisTemplate redisTemplate;
    private final String queueName;
    private final List<String> receivedEvents = new CopyOnWriteArrayList<>();
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    public BenevoleEventConsumer(
            StringRedisTemplate redisTemplate,
            @Value("${app.redis.events-queue:events:benevoles}") String queueName) {
        this.redisTemplate = redisTemplate;
        this.queueName = queueName;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void startConsuming() {
        executor.submit(() -> {
            while (!Thread.currentThread().isInterrupted()) {
                try {
                    String payload = redisTemplate.opsForList().rightPop(queueName, Duration.ofSeconds(5));
                    if (payload != null) {
                        receivedEvents.add(payload);
                        log.info("Événement reçu depuis [{}]: {}", queueName, payload);
                    }
                } catch (Exception ex) {
                    log.warn("Erreur temporaire de lecture Redis sur [{}]: {}", queueName, ex.getMessage());
                }
            }
        });
    }

    public List<String> getReceivedEvents() {
        return receivedEvents;
    }
}

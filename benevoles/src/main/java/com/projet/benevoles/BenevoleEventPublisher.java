package com.projet.benevoles;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * Émetteur d'événements : publie un message JSON dans la file Redis
 * (LPUSH sur "events:benevoles"). Le service notifications le consomme (BRPOP).
 *
 * Si Redis est indisponible, l'erreur est journalisée mais ne remonte pas :
 * l'inscription du bénévole (déjà enregistrée en base) n'est pas annulée.
 */
@Component
public class BenevoleEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(BenevoleEventPublisher.class);

    private final StringRedisTemplate redisTemplate;
    private final String queueName;

    public BenevoleEventPublisher(
            StringRedisTemplate redisTemplate,
            @Value("${app.redis.events-queue:events:benevoles}") String queueName) {
        this.redisTemplate = redisTemplate;
        this.queueName = queueName;
    }

    /**
     * @return true si l'événement a été publié, false si Redis était indisponible
     */
    public boolean publish(String eventType, Map<String, String> data) {
        String dataJson = data.entrySet().stream()
                .map(e -> "\"" + escape(e.getKey()) + "\":\"" + escape(e.getValue()) + "\"")
                .collect(Collectors.joining(",", "{", "}"));

        String json = String.format(
                "{\"eventId\":\"%s\",\"timestamp\":\"%s\",\"eventType\":\"%s\",\"source\":\"service-benevoles\",\"data\":%s}",
                UUID.randomUUID(),
                Instant.now(),
                escape(eventType),
                dataJson
        );

        try {
            redisTemplate.opsForList().leftPush(queueName, json);
            log.info("Événement publié dans [{}] : {}", queueName, json);
            return true;
        } catch (Exception ex) {
            log.warn("Redis indisponible, événement non publié dans [{}] : {}", queueName, ex.getMessage());
            return false;
        }
    }

    private String escape(String value) {
        if (value == null) {
            return "";
        }
        return value
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r")
                .replace("\t", "\\t");
    }
}

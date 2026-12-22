package com.grupix.campaign.worker;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Range;
import org.springframework.data.redis.RedisSystemException;
import org.springframework.data.redis.connection.stream.Consumer;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.PendingMessage;
import org.springframework.data.redis.connection.stream.PendingMessages;
import org.springframework.data.redis.connection.stream.ReadOffset;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.connection.stream.StreamOffset;
import org.springframework.data.redis.connection.stream.StreamReadOptions;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * Fila de publicações no Redis Stream {@code grupix:publications} com o consumer group
 * {@code senders}. A fila só carrega o id: o estado verdadeiro está no PostgreSQL, então uma
 * mensagem repetida ou perdida nunca causa envio duplicado (ver {@code PublicationRepository#claim}).
 */
@Component
public class PublicationQueue {

    private static final Logger log = LoggerFactory.getLogger(PublicationQueue.class);
    static final String STREAM = "grupix:publications";
    static final String GROUP = "senders";

    public record Message(RecordId recordId, UUID publicationId) {
    }

    private final StringRedisTemplate redis;

    public PublicationQueue(StringRedisTemplate redis) {
        this.redis = redis;
    }

    public void ensureGroup() {
        try {
            redis.execute((org.springframework.data.redis.core.RedisCallback<Object>) c -> {
                c.streamCommands().xGroupCreate(STREAM.getBytes(), GROUP, ReadOffset.from("0"), true);
                return null;
            });
        } catch (RedisSystemException ex) {
            if (!isBusyGroup(ex)) {
                throw ex;
            }
        }
    }

    /** "BUSYGROUP": o grupo já existe (outro consumidor criou antes). A mensagem vem na causa. */
    private static boolean isBusyGroup(Throwable ex) {
        for (Throwable t = ex; t != null; t = t.getCause()) {
            if (t.getMessage() != null && t.getMessage().contains("BUSYGROUP")) {
                return true;
            }
        }
        return false;
    }

    public void add(List<UUID> publicationIds) {
        for (UUID id : publicationIds) {
            redis.opsForStream().add(StreamRecords.newRecord().in(STREAM).ofMap(Map.of("id", id.toString())));
        }
    }

    public List<Message> read(String consumer, int count, Duration block) {
        @SuppressWarnings("unchecked")
        List<MapRecord<String, Object, Object>> records = redis.opsForStream().read(
                Consumer.from(GROUP, consumer),
                StreamReadOptions.empty().count(count).block(block),
                StreamOffset.create(STREAM, ReadOffset.lastConsumed()));
        if (records == null) {
            return List.of();
        }
        return records.stream().map(r -> {
            Object id = r.getValue().get("id");
            UUID publicationId;
            try {
                publicationId = UUID.fromString(String.valueOf(id));
            } catch (IllegalArgumentException ex) {
                publicationId = null;
            }
            return new Message(r.getId(), publicationId);
        }).toList();
    }

    public void ack(RecordId recordId) {
        redis.opsForStream().acknowledge(STREAM, GROUP, recordId);
        redis.opsForStream().delete(STREAM, recordId);
    }

    /**
     * Remove da fila mensagens entregues a um consumidor que parou (ex.: worker reiniciado) há mais
     * de {@code idle}. A publicação continua PENDING no banco e volta para a fila pelo enfileirador.
     */
    public int dropAbandoned(Duration idle) {
        PendingMessages pending = redis.opsForStream().pending(STREAM, GROUP, Range.unbounded(), 100);
        int dropped = 0;
        for (PendingMessage m : pending) {
            if (m.getElapsedTimeSinceLastDelivery().compareTo(idle) > 0) {
                ack(m.getId());
                dropped++;
            }
        }
        if (dropped > 0) {
            log.info("{} mensagens abandonadas removidas da fila de publicações", dropped);
        }
        return dropped;
    }
}

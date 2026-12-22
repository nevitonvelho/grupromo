package com.grupix.campaign.worker;

import com.grupix.campaign.PublishingProperties;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

/**
 * Limites de envio por número, no Redis (valem para todos os workers):
 * <ul>
 *   <li>um envio por vez por número (trava com dono);</li>
 *   <li>intervalo mínimo entre mensagens, com acréscimo aleatório (evita padrão de robô);</li>
 *   <li>máximo por hora e por dia (contam apenas envios bem-sucedidos).</li>
 * </ul>
 */
@Component
public class SendThrottle {

    private static final Duration LOCK_TTL = Duration.ofMinutes(4);
    private static final DateTimeFormatter HOUR = DateTimeFormatter.ofPattern("yyyyMMddHH");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final DefaultRedisScript<Long> RELEASE = new DefaultRedisScript<>(
            "if redis.call('get', KEYS[1]) == ARGV[1] then return redis.call('del', KEYS[1]) else return 0 end",
            Long.class);

    public sealed interface Decision permits Acquired, Wait {
    }

    /** Pode enviar agora; {@code token} libera a trava depois. */
    public record Acquired(String token) implements Decision {
    }

    /** Ainda não: tente de novo a partir de {@code until}. */
    public record Wait(Instant until, String reason) implements Decision {
    }

    private final StringRedisTemplate redis;
    private final PublishingProperties props;

    public SendThrottle(StringRedisTemplate redis, PublishingProperties props) {
        this.redis = redis;
        this.props = props;
    }

    public Decision acquire(UUID instanceId, Instant now) {
        String token = UUID.randomUUID().toString();
        if (!Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(lockKey(instanceId), token, LOCK_TTL))) {
            return new Wait(now.plusSeconds(5), "outro envio deste número em andamento");
        }
        String next = redis.opsForValue().get(nextKey(instanceId));
        if (next != null && Long.parseLong(next) > now.toEpochMilli()) {
            release(instanceId, token);
            return new Wait(Instant.ofEpochMilli(Long.parseLong(next)), "intervalo entre mensagens");
        }
        ZonedDateTime z = now.atZone(props.zone());
        if (count(hourKey(instanceId, z)) >= props.maxPerHour()) {
            release(instanceId, token);
            return new Wait(z.truncatedTo(ChronoUnit.HOURS).plusHours(1).toInstant(), "limite por hora do número");
        }
        if (count(dayKey(instanceId, z)) >= props.maxPerDay()) {
            release(instanceId, token);
            return new Wait(z.toLocalDate().plusDays(1).atStartOfDay(props.zone()).toInstant(), "limite diário do número");
        }
        return new Acquired(token);
    }

    /** Mensagens enviadas hoje pelo número (fuso das publicações). */
    public long sentToday(UUID instanceId, Instant now) {
        return count(dayKey(instanceId, now.atZone(props.zone())));
    }

    /** Envio concluído: conta nos limites e define quando o número pode enviar de novo. */
    public void recordSent(UUID instanceId, String token, Instant now, int intervalSeconds) {
        ZonedDateTime z = now.atZone(props.zone());
        increment(hourKey(instanceId, z), Duration.ofHours(2));
        increment(dayKey(instanceId, z), Duration.ofDays(2));
        long base = Math.max(intervalSeconds * 1000L, props.minInterval().toMillis());
        long wait = base + (long) (base * props.jitterRatio() * ThreadLocalRandom.current().nextDouble());
        setNext(instanceId, now.plusMillis(wait));
        release(instanceId, token);
    }

    /** Falha: respeita o intervalo mínimo antes de usar o número de novo. */
    public void recordFailure(UUID instanceId, String token, Instant now) {
        setNext(instanceId, now.plus(props.minInterval()));
        release(instanceId, token);
    }

    public void release(UUID instanceId, String token) {
        redis.execute(RELEASE, List.of(lockKey(instanceId)), token);
    }

    private void setNext(UUID instanceId, Instant at) {
        redis.opsForValue().set(nextKey(instanceId), Long.toString(at.toEpochMilli()), Duration.ofDays(1));
    }

    private long count(String key) {
        String v = redis.opsForValue().get(key);
        return v == null ? 0 : Long.parseLong(v);
    }

    private void increment(String key, Duration ttl) {
        Long v = redis.opsForValue().increment(key);
        if (v != null && v == 1L) {
            redis.expire(key, ttl);
        }
    }

    static String lockKey(UUID id) {
        return "pub:lock:" + id;
    }

    static String nextKey(UUID id) {
        return "pub:next:" + id;
    }

    private static String hourKey(UUID id, ZonedDateTime z) {
        return "pub:h:" + id + ":" + HOUR.format(z);
    }

    private static String dayKey(UUID id, ZonedDateTime z) {
        return "pub:d:" + id + ":" + DAY.format(z);
    }
}

package com.grupix.shared.ratelimit;

import com.grupix.shared.crypto.Tokens;
import com.grupix.shared.error.BusinessException;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Limitador de tentativas por janela fixa no Redis (compartilhado entre réplicas).
 * As chaves são hasheadas para não gravar e-mails/IPs em texto no Redis.
 */
@Component
public class RateLimiter {

    private final StringRedisTemplate redis;
    private final boolean enabled;

    public RateLimiter(StringRedisTemplate redis, @Value("${grupix.rate-limit.enabled:true}") boolean enabled) {
        this.redis = redis;
        this.enabled = enabled;
    }

    /**
     * Registra uma tentativa e lança 429 se o limite da janela for excedido.
     *
     * @param scope    tipo de operação (ex.: "login-ip")
     * @param subject  quem está tentando (IP, e-mail)
     */
    public void check(String scope, String subject, int limit, Duration window) {
        if (!enabled) {
            return;
        }
        String key = "rl:" + scope + ":" + Tokens.sha256Hex(subject == null ? "" : subject.toLowerCase());
        Long count = redis.opsForValue().increment(key);
        if (count != null && count == 1L) {
            redis.expire(key, window);
        }
        if (count != null && count > limit) {
            throw new BusinessException(HttpStatus.TOO_MANY_REQUESTS, "rate-limited",
                    "Muitas tentativas. Aguarde alguns minutos e tente novamente.");
        }
    }
}

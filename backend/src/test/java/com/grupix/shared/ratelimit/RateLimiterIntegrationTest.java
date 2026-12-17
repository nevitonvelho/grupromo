package com.grupix.shared.ratelimit;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.grupix.shared.error.BusinessException;
import com.grupix.support.IntegrationTest;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;

@IntegrationTest
class RateLimiterIntegrationTest {

    @Autowired StringRedisTemplate redis;

    @Test
    void blocksAfterLimitWithinWindow() {
        RateLimiter limiter = new RateLimiter(redis, true);
        String subject = UUID.randomUUID().toString();
        for (int i = 0; i < 3; i++) {
            limiter.check("test", subject, 3, Duration.ofMinutes(1));
        }
        assertThatThrownBy(() -> limiter.check("test", subject, 3, Duration.ofMinutes(1)))
            .isInstanceOfSatisfying(BusinessException.class,
                    ex -> org.assertj.core.api.Assertions.assertThat(ex.getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS));
        // Outro sujeito não é afetado
        limiter.check("test", UUID.randomUUID().toString(), 3, Duration.ofMinutes(1));
    }
}

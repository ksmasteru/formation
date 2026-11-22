package com.docuMind.backend.config;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import com.docuMind.backend.exception.TooManyRequestsException;

class RateLimiterTest {

    private StringRedisTemplate redis;
    private ValueOperations<String, String> values;
    private RateLimiter limiter;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        redis = mock(StringRedisTemplate.class);
        values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        limiter = new RateLimiter(redis);
    }

    @Test
    void theFirstCallOfAMinuteStartsTheCounterAndPasses() {
        when(values.increment(anyString())).thenReturn(1L);
        assertDoesNotThrow(() -> limiter.check("login:ip:1.2.3.4", 10));
        verify(redis).expire(anyString(), eq(Duration.ofMinutes(2)));
    }

    @Test
    void theCallPastTheLimitIsRefused() {
        when(values.increment(anyString())).thenReturn(11L);
        assertThrows(TooManyRequestsException.class, () -> limiter.check("login:ip:1.2.3.4", 10));
        verify(redis, never()).expire(anyString(), eq(Duration.ofMinutes(2)));
    }

    @Test
    void callsPassWhenRedisIsDown() {
        when(values.increment(anyString())).thenThrow(new RedisConnectionFailureException("down"));
        assertDoesNotThrow(() -> limiter.check("ask:user:a@b.c", 1));
    }
}

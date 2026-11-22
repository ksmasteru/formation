package com.docuMind.backend.config;

import java.time.Duration;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import com.docuMind.backend.exception.TooManyRequestsException;

// A fixed-window rate limit in Redis: one counter per key and minute ("rate:<key>:<minute>"),
// which expires after two minutes. check(...) throws TooManyRequestsException (429) past the limit.
// If Redis is down, calls are let through: being reachable matters more than the limit.
// Behind a reverse proxy every client shares the proxy's address, so per-address keys then
// become global unless the proxy's X-Forwarded-For is trusted (not done here).
@Component
public class RateLimiter {

    private final StringRedisTemplate redis;

    public RateLimiter(StringRedisTemplate redis) {
        this.redis = redis;
    }

    // key: what is counted, e.g. "login:ip:10.0.0.1"; perMinute: calls allowed in one minute
    public void check(String key, int perMinute) {
        if (overLimit(key, perMinute))
            throw new TooManyRequestsException("Trop de tentatives. Réessayez dans une minute.");
    }

    boolean overLimit(String key, int perMinute) {
        String bucket = "rate:" + key + ":" + (System.currentTimeMillis() / 60_000);
        try {
            Long count = redis.opsForValue().increment(bucket);
            if (count != null && count == 1)
                redis.expire(bucket, Duration.ofMinutes(2));
            return count != null && count > perMinute;
        }
        catch (RuntimeException redisDown) {
            return false;
        }
    }
}

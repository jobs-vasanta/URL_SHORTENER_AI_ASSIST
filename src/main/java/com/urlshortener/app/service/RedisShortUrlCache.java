package com.urlshortener.app.service;

import java.util.Optional;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

@Service
public class RedisShortUrlCache {

    private final StringRedisTemplate redisTemplate;

    public RedisShortUrlCache(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    /**
     * Retrieves the original URL by short key from Redis when available.
     */
    public Optional<String> get(String shortKey) {
        try {
            String originalUrl = redisTemplate.opsForValue().get(shortKey);
            return Optional.ofNullable(originalUrl);
        } catch (Exception ex) {
            return Optional.empty();
        }
    }

    /**
     * Retrieves the short key for a known original URL from Redis when available.
     */
    public Optional<String> getShortKey(String originalUrl) {
        try {
            String shortKey = redisTemplate.opsForValue().get(originalUrl);
            return Optional.ofNullable(shortKey);
        } catch (Exception ex) {
            return Optional.empty();
        }
    }

    /**
     * Stores a short-key-to-original-url mapping and the reverse lookup in Redis.
     */
    public void put(String shortKey, String originalUrl) {
        try {
            redisTemplate.opsForValue().set(shortKey, originalUrl);
            redisTemplate.opsForValue().set(originalUrl, shortKey);
        } catch (Exception ex) {
            // Ignore cache write failures so the main flow still works.
        }
    }
}

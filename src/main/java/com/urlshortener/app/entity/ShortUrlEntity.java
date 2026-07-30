package com.urlshortener.app.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;

@Entity
@Table(
    name = "short_urls",
    uniqueConstraints = {
        @UniqueConstraint(name = "uk_short_urls_short_key", columnNames = "short_key"),
        @UniqueConstraint(name = "uk_short_urls_original_url", columnNames = "original_url")
    }
)
public class ShortUrlEntity {

    public static final String SHORT_KEY_CONSTRAINT = "uk_short_urls_short_key";
    public static final String ORIGINAL_URL_CONSTRAINT = "uk_short_urls_original_url";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "short_key", nullable = false, unique = true, length = 32)
    private String shortKey;

    @Column(name = "original_url", nullable = false, length = 2048)
    private String originalUrl;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    public ShortUrlEntity() {
    }

    public ShortUrlEntity(String shortKey, String originalUrl) {
        this.shortKey = shortKey;
        this.originalUrl = originalUrl;
    }

    public Long getId() {
        return id;
    }

    public String getShortKey() {
        return shortKey;
    }

    public String getOriginalUrl() {
        return originalUrl;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}

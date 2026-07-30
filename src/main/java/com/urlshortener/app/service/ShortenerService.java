package com.urlshortener.app.service;

import com.urlshortener.app.dto.ShortenResponse;
import com.urlshortener.app.entity.ShortUrlEntity;
import com.urlshortener.app.repository.ShortUrlRepository;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ShortenerService {

    private final ShortUrlRepository repository;
    private final RedisShortUrlCache cache;
    private final Base62ShortKeyGenerator keyGenerator;
    private final ZooKeeperShortKeySequence sequence;

    public ShortenerService(
        ShortUrlRepository repository,
        RedisShortUrlCache cache,
        Base62ShortKeyGenerator keyGenerator,
        ZooKeeperShortKeySequence sequence
    ) {
        this.repository = repository;
        this.cache = cache;
        this.keyGenerator = keyGenerator;
        this.sequence = sequence;
    }

    /**
     * Shortens a valid URL and reuses an existing mapping when the same original URL was already shortened.
     * The lookup order is Redis cache first, then the database.
     */
    @Transactional
    public ShortenResponse shorten(String originalUrl) {
        validateUrl(originalUrl);

        Optional<String> cachedShortKey = cache.getShortKey(originalUrl);
        if (cachedShortKey.isPresent()) {
            return new ShortenResponse(cachedShortKey.get(), originalUrl);
        }

        Optional<ShortUrlEntity> existingEntity = repository.findByOriginalUrl(originalUrl);
        if (existingEntity.isPresent()) {
            String existingShortKey = existingEntity.get().getShortKey();
            cache.put(existingShortKey, originalUrl);
            return new ShortenResponse(existingShortKey, originalUrl);
        }

        String shortKey = generateUniqueShortKey(originalUrl);
        cache.put(shortKey, originalUrl);
        return new ShortenResponse(shortKey, originalUrl);
    }

    /**
     * Resolves a short key back to the original URL.
     * Redis is checked first for fast lookup; if the mapping is missing there, the database is used.
     */
    @Transactional(readOnly = true)
    public String resolve(String shortKey) {
        Optional<String> cachedUrl = cache.get(shortKey);
        if (cachedUrl.isPresent()) {
            return cachedUrl.get();
        }

        return repository.findByShortKey(shortKey)
            .map(ShortUrlEntity::getOriginalUrl)
            .map(url -> {
                cache.put(shortKey, url);
                return url;
            })
            .orElseThrow(() -> new IllegalArgumentException("Short URL not found"));
    }

    /**
     * Generates a unique short key for the provided URL, reusing an existing record if the URL already exists.
     * A small retry loop covers short-key collisions during persistence.
     */
    private String generateUniqueShortKey(String originalUrl) {
        Optional<ShortUrlEntity> existingEntity = repository.findByOriginalUrl(originalUrl);
        if (existingEntity.isPresent()) {
            String existingShortKey = existingEntity.get().getShortKey();
            cache.put(existingShortKey, originalUrl);
            return existingShortKey;
        }

        for (int attempt = 0; attempt < 10; attempt++) {
            String shortKey = keyGenerator.encode(sequence.nextId());
            try {
                repository.saveAndFlush(new ShortUrlEntity(shortKey, originalUrl));
                return shortKey;
            } catch (DataIntegrityViolationException ex) {
                if (!isShortKeyConstraintViolation(ex)) {
                    throw ex;
                }
            }
        }

        throw new IllegalStateException("Unable to generate a unique short key for the provided URL");
    }

    private boolean isShortKeyConstraintViolation(DataIntegrityViolationException ex) {
        return ex.getMostSpecificCause() != null
            && ex.getMostSpecificCause().getMessage() != null
            && ex.getMostSpecificCause().getMessage().contains("uk_short_urls_short_key");
    }

    /**
     * Validates that the supplied string is a syntactically valid absolute URL.
     */
    private void validateUrl(String originalUrl) {
        try {
            URI uri = new URI(originalUrl);
            if (uri.getScheme() == null || uri.getHost() == null) {
                throw new IllegalArgumentException("Invalid URL");
            }
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException("Invalid URL", e);
        }
    }
}

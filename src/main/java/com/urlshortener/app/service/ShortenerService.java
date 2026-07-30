package com.urlshortener.app.service;

import com.urlshortener.app.dto.ShortenResponse;
import com.urlshortener.app.entity.ShortUrlEntity;
import com.urlshortener.app.exception.ShortUrlNotFoundException;
import com.urlshortener.app.repository.ShortUrlRepository;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ShortenerService {

    private static final int MAX_INSERT_ATTEMPTS = 10;

    private final ShortUrlRepository repository;
    private final RedisShortUrlCache cache;
    private final Base62ShortKeyGenerator keyGenerator;
    private final ZooKeeperShortKeySequence sequence;
    private final Set<String> allowedSchemes;

    public ShortenerService(
        ShortUrlRepository repository,
        RedisShortUrlCache cache,
        Base62ShortKeyGenerator keyGenerator,
        ZooKeeperShortKeySequence sequence,
        @Value("${app.url.allowed-schemes:http,https}") String allowedSchemesCsv
    ) {
        this.repository = repository;
        this.cache = cache;
        this.keyGenerator = keyGenerator;
        this.sequence = sequence;
        this.allowedSchemes = Arrays.stream(allowedSchemesCsv.split(","))
            .map(String::trim)
            .map(scheme -> scheme.toLowerCase(Locale.ROOT))
            .filter(scheme -> !scheme.isEmpty())
            .collect(Collectors.toUnmodifiableSet());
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
            .orElseThrow(() -> new ShortUrlNotFoundException(shortKey));
    }

    /**
     * Generates a unique short key, retrying on short-key collisions and reusing the
     * existing row if a concurrent request already inserted the same original URL.
     */
    private String generateUniqueShortKey(String originalUrl) {
        for (int attempt = 0; attempt < MAX_INSERT_ATTEMPTS; attempt++) {
            String shortKey = keyGenerator.encode(sequence.nextId());
            try {
                repository.saveAndFlush(new ShortUrlEntity(shortKey, originalUrl));
                return shortKey;
            } catch (DataIntegrityViolationException ex) {
                String constraintName = extractConstraintName(ex);
                if (ShortUrlEntity.ORIGINAL_URL_CONSTRAINT.equals(constraintName)) {
                    return repository.findByOriginalUrl(originalUrl)
                        .map(ShortUrlEntity::getShortKey)
                        .orElseThrow(() -> ex);
                }
                if (!ShortUrlEntity.SHORT_KEY_CONSTRAINT.equals(constraintName)) {
                    throw ex;
                }
                // short-key collision: retry with a newly generated key
            }
        }

        throw new IllegalStateException("Unable to generate a unique short key for the provided URL");
    }

    private String extractConstraintName(DataIntegrityViolationException ex) {
        Throwable cause = ex.getCause();
        if (cause instanceof ConstraintViolationException cve) {
            return cve.getConstraintName();
        }
        return null;
    }

    /**
     * Validates that the supplied string is a syntactically valid absolute URL with an allowed scheme.
     */
    private void validateUrl(String originalUrl) {
        try {
            URI uri = new URI(originalUrl);
            if (uri.getScheme() == null || uri.getHost() == null) {
                throw new IllegalArgumentException("Invalid URL");
            }
            if (!allowedSchemes.contains(uri.getScheme().toLowerCase(Locale.ROOT))) {
                throw new IllegalArgumentException("URL scheme is not allowed: " + uri.getScheme());
            }
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException("Invalid URL", e);
        }
    }
}

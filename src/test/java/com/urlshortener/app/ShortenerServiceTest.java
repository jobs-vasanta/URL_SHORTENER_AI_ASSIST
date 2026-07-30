package com.urlshortener.app;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.urlshortener.app.dto.ShortenResponse;
import com.urlshortener.app.entity.ShortUrlEntity;
import com.urlshortener.app.exception.ShortUrlNotFoundException;
import com.urlshortener.app.repository.ShortUrlRepository;
import com.urlshortener.app.service.Base62ShortKeyGenerator;
import com.urlshortener.app.service.RedisShortUrlCache;
import com.urlshortener.app.service.ShortenerService;
import com.urlshortener.app.service.ZooKeeperShortKeySequence;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.dao.DataIntegrityViolationException;

class ShortenerServiceTest {

    private final ShortUrlRepository repository = Mockito.mock(ShortUrlRepository.class);
    private final RedisShortUrlCache cache = Mockito.mock(RedisShortUrlCache.class);

    // Mockito.mock() bypasses the real constructor, so no network connection to ZooKeeper is made here.
    private final ZooKeeperShortKeySequence sequence = Mockito.mock(ZooKeeperShortKeySequence.class);

    private final ShortenerService service = new ShortenerService(
        repository,
        cache,
        new Base62ShortKeyGenerator(),
        sequence,
        "http,https"
    );

    ShortenerServiceTest() {
        AtomicLong counter = new AtomicLong(1);
        Mockito.when(sequence.nextId()).thenAnswer(invocation -> counter.getAndIncrement());
    }

    @Test
    void shortenAndResolveRoundTrip() {
        var response = service.shorten("https://example.com");

        assertThat(response.shortKey()).isNotBlank();
        assertThat(response.originalUrl()).isEqualTo("https://example.com");
    }

    @Test
    void resolveChecksRedisCacheBeforeRepository() {
        String shortKey = "abc123";
        Mockito.when(cache.get(shortKey)).thenReturn(Optional.of("https://cached.example"));

        String resolvedUrl = service.resolve(shortKey);

        assertThat(resolvedUrl).isEqualTo("https://cached.example");
        Mockito.verify(repository, Mockito.never()).findByShortKey(shortKey);
    }

    @Test
    void returnsExistingShortKeyWhenUrlWasAlreadyShortened() {
        Mockito.when(cache.getShortKey("https://example.com")).thenReturn(Optional.of("existing-key"));

        ShortenResponse response = service.shorten("https://example.com");

        assertThat(response.shortKey()).isEqualTo("existing-key");
        assertThat(response.originalUrl()).isEqualTo("https://example.com");
        Mockito.verify(repository, Mockito.never()).save(Mockito.any());
    }

    @Test
    void reusesExistingShortKeyWhenConcurrentInsertViolatesOriginalUrlConstraint() {
        String originalUrl = "https://race.example";
        ShortUrlEntity winner = new ShortUrlEntity("winner-key", originalUrl);

        Mockito.when(repository.findByOriginalUrl(originalUrl))
            .thenReturn(Optional.empty())
            .thenReturn(Optional.of(winner));
        Mockito.when(repository.saveAndFlush(Mockito.any(ShortUrlEntity.class)))
            .thenThrow(new DataIntegrityViolationException(
                "duplicate original_url",
                new ConstraintViolationException("duplicate", null, ShortUrlEntity.ORIGINAL_URL_CONSTRAINT)
            ));

        ShortenResponse response = service.shorten(originalUrl);

        assertThat(response.shortKey()).isEqualTo("winner-key");
    }

    @Test
    void resolveThrowsNotFoundExceptionForUnknownShortKey() {
        Mockito.when(cache.get("missing")).thenReturn(Optional.empty());
        Mockito.when(repository.findByShortKey("missing")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.resolve("missing"))
            .isInstanceOf(ShortUrlNotFoundException.class);
    }

    @Test
    void rejectsInvalidUrls() {
        assertThatThrownBy(() -> service.shorten("not-a-valid-url"))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsDisallowedSchemes() {
        assertThatThrownBy(() -> service.shorten("ftp://example.com/file"))
            .isInstanceOf(IllegalArgumentException.class);
    }
}

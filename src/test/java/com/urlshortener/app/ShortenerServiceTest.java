package com.urlshortener.app;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.urlshortener.app.dto.ShortenResponse;
import com.urlshortener.app.repository.ShortUrlRepository;
import com.urlshortener.app.service.Base62ShortKeyGenerator;
import com.urlshortener.app.service.RedisShortUrlCache;
import com.urlshortener.app.service.ShortenerService;
import com.urlshortener.app.service.ZooKeeperShortKeySequence;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

class ShortenerServiceTest {

    private final ShortUrlRepository repository = Mockito.mock(ShortUrlRepository.class);
    private final RedisShortUrlCache cache = Mockito.mock(RedisShortUrlCache.class);
    private final ShortenerService service = new ShortenerService(
        repository,
        cache,
        new Base62ShortKeyGenerator(),
        new ZooKeeperShortKeySequence("localhost:2181", "url-shortener", "/sequences/short-keys")
    );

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
    void rejectsInvalidUrls() {
        assertThatThrownBy(() -> service.shorten("not-a-valid-url"))
            .isInstanceOf(IllegalArgumentException.class);
    }
}

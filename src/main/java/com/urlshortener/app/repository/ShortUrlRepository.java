package com.urlshortener.app.repository;

import com.urlshortener.app.entity.ShortUrlEntity;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface ShortUrlRepository extends JpaRepository<ShortUrlEntity, Long> {
    Optional<ShortUrlEntity> findByShortKey(String shortKey);
    Optional<ShortUrlEntity> findByOriginalUrl(String originalUrl);
}

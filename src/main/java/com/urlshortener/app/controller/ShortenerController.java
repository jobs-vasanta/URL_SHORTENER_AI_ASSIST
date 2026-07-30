package com.urlshortener.app.controller;

import com.urlshortener.app.dto.ShortenRequest;
import com.urlshortener.app.dto.ShortenResponse;
import com.urlshortener.app.service.ShortenerService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

@RestController
@RequestMapping("/api")
public class ShortenerController {

    private final ShortenerService shortenerService;

    public ShortenerController(ShortenerService shortenerService) {
        this.shortenerService = shortenerService;
    }

    /**
     * Accepts a request to shorten a valid URL and returns the generated or existing short key.
     */
    @PostMapping("/shorten")
    public ResponseEntity<ShortenResponse> shorten(@Valid @RequestBody ShortenRequest request) {
        ShortenResponse response = shortenerService.shorten(request.url());
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    /**
     * Resolves a short key to the original URL and issues an HTTP redirect.
     */
    @GetMapping("/{shortKey}")
    public ResponseEntity<Void> redirect(@PathVariable String shortKey) {
        String targetUrl = shortenerService.resolve(shortKey);
        return ResponseEntity.status(HttpStatus.FOUND)
            .location(java.net.URI.create(targetUrl))
            .build();
    }
}

package com.urlshortener.app.exception;

public class ShortUrlNotFoundException extends RuntimeException {

    public ShortUrlNotFoundException(String shortKey) {
        super("Short URL not found: " + shortKey);
    }
}

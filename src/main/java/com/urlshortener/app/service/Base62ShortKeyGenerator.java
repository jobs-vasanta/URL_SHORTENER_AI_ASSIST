package com.urlshortener.app.service;

import org.springframework.stereotype.Component;

@Component
public class Base62ShortKeyGenerator {

    private static final String ALPHABET = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ";
    private static final int BASE = ALPHABET.length();

    public String encode(long value) {
        if (value < 0) {
            throw new IllegalArgumentException("value must be non-negative");
        }
        if (value == 0) {
            return "0";
        }

        StringBuilder builder = new StringBuilder();
        while (value > 0) {
            int remainder = (int) (value % BASE);
            builder.append(ALPHABET.charAt(remainder));
            value /= BASE;
        }

        return builder.reverse().toString();
    }
}

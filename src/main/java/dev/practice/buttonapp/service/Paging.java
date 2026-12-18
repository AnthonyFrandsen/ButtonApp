package dev.practice.buttonapp.service;

import dev.practice.buttonapp.error.ApiException;

/** 1-based page, default size 50, maximum 500. */
public record Paging(int page, int size) {

    public static final int DEFAULT_SIZE = 50;
    public static final int MAX_SIZE = 500;

    public static Paging of(int page, int size) {
        if (page < 1) {
            throw ApiException.badRequest("page must be 1 or greater");
        }
        if (size < 1 || size > MAX_SIZE) {
            throw ApiException.badRequest("size must be between 1 and " + MAX_SIZE);
        }
        return new Paging(page, size);
    }

    public long offset() {
        return (long) (page - 1) * size;
    }
}

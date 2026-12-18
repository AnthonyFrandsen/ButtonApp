package dev.practice.buttonapp.domain;

/** The minimal per-request authorization data read from PostgreSQL. */
public record AuthRow(
    long id,
    String username,
    Role role,
    AccountStatus status,
    long tokenVersion
) {}

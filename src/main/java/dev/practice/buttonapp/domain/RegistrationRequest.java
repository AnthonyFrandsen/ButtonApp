package dev.practice.buttonapp.domain;

import java.time.OffsetDateTime;

public record RegistrationRequest(
    long id,
    String username,
    String passwordHash,
    RegistrationStatus status,
    OffsetDateTime createdAt,
    OffsetDateTime decidedAt
) {}

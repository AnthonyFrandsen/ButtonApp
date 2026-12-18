package dev.practice.buttonapp.domain;

import java.time.OffsetDateTime;

public record Account(
    long id,
    String username,
    String passwordHash,
    Role role,
    AccountStatus status,
    long tokenVersion,
    long score,
    OffsetDateTime lastLogin,
    OffsetDateTime lastActive,
    OffsetDateTime lastPress,
    OffsetDateTime createdAt
) {}

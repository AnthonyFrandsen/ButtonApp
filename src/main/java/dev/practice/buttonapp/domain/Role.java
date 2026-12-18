package dev.practice.buttonapp.domain;

/** Declared lowest to highest; ordinal order is the tier order. */
public enum Role {
    USER,
    ADMIN,
    SUPERADMIN;

    public boolean isHigherThan(Role other) {
        return this.ordinal() > other.ordinal();
    }
}

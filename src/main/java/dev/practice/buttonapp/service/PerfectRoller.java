package dev.practice.buttonapp.service;

/**
 * Decides whether the button becomes perfect after an accepted press. Replace the bean in tests for
 * deterministic outcomes.
 */
@FunctionalInterface
public interface PerfectRoller {
    boolean roll();
}

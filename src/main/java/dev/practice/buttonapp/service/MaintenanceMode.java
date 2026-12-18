package dev.practice.buttonapp.service;

import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.stereotype.Component;

/**
 * Runtime switch for maintenance mode, read by {@code MaintenanceFilter} on every API request.
 *
 * The flag lives in an {@link AtomicBoolean} in this singleton bean, so every request thread sees a write
 * immediately without locking. That only works for a single instance: a multi-instance deployment would keep
 * the flag in shared storage (Redis or PostgreSQL) so that all instances agree.
 */
@Component
public class MaintenanceMode {

    private final AtomicBoolean enabled = new AtomicBoolean(false);

    public boolean isEnabled() {
        return enabled.get();
    }

    public void set(boolean value) {
        enabled.set(value);
    }
}

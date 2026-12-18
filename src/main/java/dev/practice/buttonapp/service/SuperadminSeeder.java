package dev.practice.buttonapp.service;

import dev.practice.buttonapp.config.AppProperties;
import dev.practice.buttonapp.domain.Role;
import dev.practice.buttonapp.repository.AccountRepository;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/** Seeds the first Superadmin from environment variables when none exists. Fails fast if they are unusable. */
@Component
public class SuperadminSeeder implements ApplicationRunner {

    private final AccountRepository accounts;
    private final PasswordEncoder encoder;
    private final AppProperties props;
    private final AuditLog audit;

    public SuperadminSeeder(AccountRepository accounts, PasswordEncoder encoder, AppProperties props, AuditLog audit) {
        this.accounts = accounts;
        this.encoder = encoder;
        this.props = props;
        this.audit = audit;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (accounts.anySuperadminExists()) {
            return;
        }
        String rawName = props.superadmin().username();
        String password = props.superadmin().password();
        if (rawName == null || rawName.isBlank() || password == null || password.isEmpty()) {
            throw new IllegalStateException(
                    "No Superadmin exists: set SUPERADMIN_USERNAME and SUPERADMIN_PASSWORD to seed the first one");
        }
        String username;
        try {
            username = UsernameRules.validated(rawName);
            PasswordRules.validate(password);
        } catch (RuntimeException e) {
            throw new IllegalStateException("Invalid initial Superadmin credentials: " + e.getMessage(), e);
        }
        String key = UsernameRules.key(username);
        if (accounts.existsByUsernameKey(key)) {
            throw new IllegalStateException("SUPERADMIN_USERNAME is already used by a non-superadmin account");
        }
        long id = accounts.insert(username, key, encoder.encode(password), Role.SUPERADMIN);
        audit.record("superadmin_seeded", id, username, id, username, null);
    }
}

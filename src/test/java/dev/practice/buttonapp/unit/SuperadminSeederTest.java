package dev.practice.buttonapp.unit;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import dev.practice.buttonapp.config.AppProperties;
import dev.practice.buttonapp.domain.Role;
import dev.practice.buttonapp.repository.AccountRepository;
import dev.practice.buttonapp.service.AuditLog;
import dev.practice.buttonapp.service.SuperadminSeeder;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

class SuperadminSeederTest {

    private final AccountRepository accounts = mock(AccountRepository.class);
    private final AuditLog audit = mock(AuditLog.class);
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);

    private SuperadminSeeder seeder(String username, String password) {
        AppProperties base = TestProps.props();
        AppProperties props = new AppProperties(
                base.jwt(), new AppProperties.Superadmin(username, password), base.button(), base.cache(), base.report(),
                base.security(), Duration.ofSeconds(5));
        return new SuperadminSeeder(accounts, encoder, props, audit);
    }

    @Test
    void seedsWhenNoSuperadminExists() {
        when(accounts.anySuperadminExists()).thenReturn(false);
        when(accounts.existsByUsernameKey(anyString())).thenReturn(false);
        when(accounts.insert(anyString(), anyString(), anyString(), any())).thenReturn(1L);
        seeder("Root Admin", "root password 12345").run(null);
        verify(accounts).insert(anyString(), anyString(), anyString(), any());
    }

    @Test
    void doesNothingWhenASuperadminAlreadyExists() {
        when(accounts.anySuperadminExists()).thenReturn(true);
        seeder("", "").run(null);
        verify(accounts, never()).insert(anyString(), anyString(), anyString(), any(Role.class));
    }

    @Test
    void failsFastWithoutCredentials() {
        when(accounts.anySuperadminExists()).thenReturn(false);
        assertThatThrownBy(() -> seeder("", "").run(null)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> seeder(null, null).run(null)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void failsFastOnInvalidCredentials() {
        when(accounts.anySuperadminExists()).thenReturn(false);
        assertThatThrownBy(() -> seeder("x1", "root password 12345").run(null))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> seeder("Root Admin", "short").run(null)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void failsFastWhenTheNameBelongsToAnotherAccount() {
        when(accounts.anySuperadminExists()).thenReturn(false);
        when(accounts.existsByUsernameKey(anyString())).thenReturn(true);
        assertThatThrownBy(() -> seeder("Root Admin", "root password 12345").run(null))
                .isInstanceOf(IllegalStateException.class);
    }
}

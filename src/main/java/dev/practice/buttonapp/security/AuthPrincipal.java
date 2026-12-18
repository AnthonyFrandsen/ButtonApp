package dev.practice.buttonapp.security;

import dev.practice.buttonapp.domain.AccountStatus;
import dev.practice.buttonapp.domain.Role;
import java.util.List;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

/** The authenticated caller for the current request, built from PostgreSQL on every request. */
public record AuthPrincipal(long id, String username, Role role, AccountStatus status) {

    /** Explicit authorities per tier; a frozen account holds none of the tier roles. */
    public List<GrantedAuthority> authorities() {
        if (status == AccountStatus.FROZEN) {
            return List.of(new SimpleGrantedAuthority("ROLE_FROZEN"));
        }
        return switch (role) {
            case USER -> List.of(new SimpleGrantedAuthority("ROLE_USER"));
            case ADMIN -> List.of(new SimpleGrantedAuthority("ROLE_USER"), new SimpleGrantedAuthority("ROLE_ADMIN"));
            case SUPERADMIN -> List.of(
                new SimpleGrantedAuthority("ROLE_USER"),
                new SimpleGrantedAuthority("ROLE_ADMIN"),
                new SimpleGrantedAuthority("ROLE_SUPERADMIN")
            );
        };
    }
}

package dev.practice.buttonapp.unit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.practice.buttonapp.domain.AccountStatus;
import dev.practice.buttonapp.domain.Role;
import dev.practice.buttonapp.error.ApiException;
import dev.practice.buttonapp.security.AuthPrincipal;
import dev.practice.buttonapp.service.PasswordRules;
import dev.practice.buttonapp.service.Paging;
import dev.practice.buttonapp.service.UsernameRules;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;

class RulesTest {

    // ---- usernames --------------------------------------------------------------------------

    @ParameterizedTest
    @ValueSource(strings = {"abc", "Alice Smith", "José", "Ñandú Perez", "abcdefghijklmnopqrstuvwxyzabcdef"})
    void validUsernamesPass(String name) {
        assertThat(UsernameRules.validated(name)).isEqualTo(name);
    }

    @Test
    void usernamesAreNormalizedToNfc() {
        assertThat(UsernameRules.validated("José")).isEqualTo("José");
    }

    @Test
    void keysAreCaseInsensitive() {
        assertThat(UsernameRules.key("ALICE")).isEqualTo(UsernameRules.key("alice"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"ab", "", " "})
    void shortUsernamesAreRejected(String name) {
        // " " is also a spacing problem; either way it is a 400.
        assertThatThrownBy(() -> UsernameRules.validated(name)).isInstanceOf(ApiException.class);
    }

    @Test
    void usernameMessages() {
        assertMessage(() -> UsernameRules.validated("ab"), "not enough characters");
        assertMessage(() -> UsernameRules.validated("a".repeat(33)), "too many characters");
        assertMessage(() -> UsernameRules.validated("a  b"), "too many spaces");
        assertMessage(() -> UsernameRules.validated(" abc"), "too many spaces");
        assertMessage(() -> UsernameRules.validated("abc "), "too many spaces");
        assertMessage(() -> UsernameRules.validated("abc1"), "invalid characters");
        assertMessage(() -> UsernameRules.validated(null), "not enough characters");
    }

    // ---- passwords --------------------------------------------------------------------------

    @Test
    void passwordBoundaries() {
        PasswordRules.validate("x".repeat(12));
        PasswordRules.validate("x".repeat(64));
        PasswordRules.validate("  leading and trailing  ");
        assertMessage(() -> PasswordRules.validate("x".repeat(11)), "not enough characters");
        assertMessage(() -> PasswordRules.validate("x".repeat(65)), "too many characters");
        assertMessage(() -> PasswordRules.validate(null), "required");
        assertMessage(() -> PasswordRules.validate("é".repeat(40)), "72 bytes");
    }

    @Test
    void bcryptByteLimit() {
        assertThat(PasswordRules.fitsBcrypt("x".repeat(72))).isTrue();
        assertThat(PasswordRules.fitsBcrypt("x".repeat(73))).isFalse();
        assertThat(PasswordRules.fitsBcrypt(null)).isFalse();
    }

    // ---- paging -----------------------------------------------------------------------------

    @Test
    void pagingBoundaries() {
        assertThat(Paging.of(1, 50).offset()).isZero();
        assertThat(Paging.of(3, 50).offset()).isEqualTo(100);
        assertThat(Paging.of(1, 500).size()).isEqualTo(500);
        assertThatThrownBy(() -> Paging.of(0, 50)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> Paging.of(1, 0)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> Paging.of(1, 501)).isInstanceOf(ApiException.class);
    }

    // ---- roles ------------------------------------------------------------------------------

    @Test
    void roleOrdering() {
        assertThat(Role.SUPERADMIN.isHigherThan(Role.ADMIN)).isTrue();
        assertThat(Role.ADMIN.isHigherThan(Role.USER)).isTrue();
        assertThat(Role.ADMIN.isHigherThan(Role.ADMIN)).isFalse();
        assertThat(Role.USER.isHigherThan(Role.ADMIN)).isFalse();
    }

    @Test
    void authoritiesInheritLowerTiersAndFrozenHasNone() {
        assertThat(authorities(Role.USER, AccountStatus.ACTIVE)).containsExactly("ROLE_USER");
        assertThat(authorities(Role.ADMIN, AccountStatus.ACTIVE)).containsExactly("ROLE_USER", "ROLE_ADMIN");
        assertThat(authorities(Role.SUPERADMIN, AccountStatus.ACTIVE))
                .containsExactly("ROLE_USER", "ROLE_ADMIN", "ROLE_SUPERADMIN");
        assertThat(authorities(Role.SUPERADMIN, AccountStatus.FROZEN)).containsExactly("ROLE_FROZEN");
    }

    // ---- ApiException -----------------------------------------------------------------------

    @Test
    void apiExceptionFactories() {
        assertThat(ApiException.badRequest("x").status()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(ApiException.unauthorized("x").status()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(ApiException.forbidden("x").status()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(ApiException.notFound("x").status()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(ApiException.conflict("x").status()).isEqualTo(HttpStatus.CONFLICT);
        ApiException tooMany = ApiException.tooManyRequests("x", 3);
        assertThat(tooMany.status()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(tooMany.retryAfterSeconds()).isEqualTo(3L);
        ApiException down = ApiException.unavailable("x", 5);
        assertThat(down.status()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(down.retryAfterSeconds()).isEqualTo(5L);
        assertThat(ApiException.conflict("x").retryAfterSeconds()).isNull();
    }

    private static java.util.List<String> authorities(Role role, AccountStatus status) {
        return new AuthPrincipal(1, "x", role, status)
                .authorities().stream().map(a -> a.getAuthority()).toList();
    }

    private static void assertMessage(Runnable action, String fragment) {
        assertThatThrownBy(action::run)
                .isInstanceOf(ApiException.class)
                .hasMessageContaining(fragment)
                .extracting(e -> ((ApiException) e).status())
                .isEqualTo(HttpStatus.BAD_REQUEST);
    }
}

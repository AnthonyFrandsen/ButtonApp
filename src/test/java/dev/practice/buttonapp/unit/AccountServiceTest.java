package dev.practice.buttonapp.unit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import dev.practice.buttonapp.domain.Account;
import dev.practice.buttonapp.domain.AccountStatus;
import dev.practice.buttonapp.domain.Role;
import dev.practice.buttonapp.error.ApiException;
import dev.practice.buttonapp.error.StoreUnavailableException;
import dev.practice.buttonapp.repository.AccountRepository;
import dev.practice.buttonapp.security.AuthPrincipal;
import dev.practice.buttonapp.service.AccountService;
import dev.practice.buttonapp.service.AuditLog;
import dev.practice.buttonapp.store.RedisStore;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

class AccountServiceTest {

    private final AccountRepository accounts = mock(AccountRepository.class);
    private final RedisStore store = mock(RedisStore.class);
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);
    private final AccountService service = new AccountService(accounts, encoder, store, mock(AuditLog.class));

    private static Account account(long id, Role role, AccountStatus status, String hash) {
        return new Account(id, "User " + id, hash, role, status, 0, 5, null, null, null, OffsetDateTime.now());
    }

    private static AuthPrincipal principal(long id, Role role) {
        return new AuthPrincipal(id, "User " + id, role, AccountStatus.ACTIVE);
    }

    private static void assertStatus(Runnable r, HttpStatus expected) {
        assertThatThrownBy(r::run)
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status()).isEqualTo(expected));
    }

    // ---- me ---------------------------------------------------------------------------------

    @Test
    void meUsesTheLiveRedisScoreWhenAvailable() {
        when(accounts.findById(1)).thenReturn(Optional.of(account(1, Role.USER, AccountStatus.ACTIVE, "h")));
        when(store.getScore(1)).thenReturn(Optional.of(42L));
        assertThat(service.me(principal(1, Role.USER)).score()).isEqualTo(42);
    }

    @Test
    void meFallsBackToThePostgresScore() {
        when(accounts.findById(1)).thenReturn(Optional.of(account(1, Role.USER, AccountStatus.ACTIVE, "h")));
        when(store.getScore(1)).thenReturn(Optional.empty());
        assertThat(service.me(principal(1, Role.USER)).score()).isEqualTo(5);
        when(store.getScore(1)).thenThrow(new StoreUnavailableException(new RuntimeException()));
        assertThat(service.me(principal(1, Role.USER)).score()).isEqualTo(5);
    }

    @Test
    void meForAMissingAccountIs401() {
        when(accounts.findById(1)).thenReturn(Optional.empty());
        assertStatus(() -> service.me(principal(1, Role.USER)), HttpStatus.UNAUTHORIZED);
    }

    @Test
    void listingDelegatesToTheRepository() {
        service.listUsers(AccountStatus.ACTIVE, dev.practice.buttonapp.service.Paging.of(2, 10));
        verify(accounts).listByStatus(AccountStatus.ACTIVE, 10, 10);
        service.countUsers(AccountStatus.FROZEN);
        verify(accounts).countByStatus(AccountStatus.FROZEN);
    }

    // ---- passwords --------------------------------------------------------------------------

    @Test
    void ownPasswordChangeBumpsTheVersion() {
        String hash = encoder.encode("current password 1");
        when(accounts.findById(1)).thenReturn(Optional.of(account(1, Role.USER, AccountStatus.ACTIVE, hash)));
        when(accounts.updatePasswordAndBumpVersion(org.mockito.ArgumentMatchers.eq(1L), org.mockito.ArgumentMatchers.anyString()))
                .thenReturn(3L);
        service.changeOwnPassword(principal(1, Role.USER), "current password 1", "a new long password");
        verify(accounts).updatePasswordAndBumpVersion(org.mockito.ArgumentMatchers.eq(1L), org.mockito.ArgumentMatchers.anyString());
    }

    @Test
    void ownPasswordChangeRejectsBadInput() {
        String hash = encoder.encode("current password 1");
        when(accounts.findById(1)).thenReturn(Optional.of(account(1, Role.USER, AccountStatus.ACTIVE, hash)));
        AuthPrincipal p = principal(1, Role.USER);
        assertStatus(() -> service.changeOwnPassword(p, "wrong password 12", "a new long password"), HttpStatus.BAD_REQUEST);
        assertStatus(() -> service.changeOwnPassword(p, null, "a new long password"), HttpStatus.BAD_REQUEST);
        assertStatus(() -> service.changeOwnPassword(p, "x".repeat(80), "a new long password"), HttpStatus.BAD_REQUEST);
        assertStatus(() -> service.changeOwnPassword(p, "current password 1", "short"), HttpStatus.BAD_REQUEST);
        verify(accounts, never()).updatePasswordAndBumpVersion(anyLong(), org.mockito.ArgumentMatchers.anyString());
    }

    @Test
    void ownPasswordChangeForAMissingAccountIs401() {
        when(accounts.findById(1)).thenReturn(Optional.empty());
        assertStatus(() -> service.changeOwnPassword(principal(1, Role.USER), "x", "y"), HttpStatus.UNAUTHORIZED);
    }

    @Test
    void resetNeverTouchesSuperadmins() {
        when(accounts.findById(2)).thenReturn(Optional.of(account(2, Role.SUPERADMIN, AccountStatus.ACTIVE, "h")));
        assertStatus(() -> service.resetPassword(principal(1, Role.SUPERADMIN), 2, "a new long password"), HttpStatus.FORBIDDEN);
        when(accounts.findById(3)).thenReturn(Optional.empty());
        assertStatus(() -> service.resetPassword(principal(1, Role.SUPERADMIN), 3, "a new long password"), HttpStatus.NOT_FOUND);
    }

    // ---- freeze -----------------------------------------------------------------------------

    @Test
    void freezeRequiresAHigherTier() {
        when(accounts.findById(2)).thenReturn(Optional.of(account(2, Role.ADMIN, AccountStatus.ACTIVE, "h")));
        assertStatus(() -> service.freeze(principal(1, Role.ADMIN), 2), HttpStatus.FORBIDDEN);
        assertStatus(() -> service.unfreeze(principal(1, Role.ADMIN), 2), HttpStatus.FORBIDDEN);
        service.freeze(principal(1, Role.SUPERADMIN), 2);
        verify(accounts).updateStatus(2, AccountStatus.FROZEN);
    }

    @Test
    void freezeAndUnfreezeAreConflictsWhenAlreadyInThatState() {
        when(accounts.findById(2)).thenReturn(Optional.of(account(2, Role.USER, AccountStatus.FROZEN, "h")));
        assertStatus(() -> service.freeze(principal(1, Role.ADMIN), 2), HttpStatus.CONFLICT);
        service.unfreeze(principal(1, Role.ADMIN), 2);
        verify(accounts).updateStatus(2, AccountStatus.ACTIVE);
        when(accounts.findById(3)).thenReturn(Optional.of(account(3, Role.USER, AccountStatus.ACTIVE, "h")));
        assertStatus(() -> service.unfreeze(principal(1, Role.ADMIN), 3), HttpStatus.CONFLICT);
        when(accounts.findById(4)).thenReturn(Optional.empty());
        assertStatus(() -> service.freeze(principal(1, Role.ADMIN), 4), HttpStatus.NOT_FOUND);
    }

    // ---- demotion ---------------------------------------------------------------------------

    @Test
    void demotionRules() {
        assertStatus(() -> service.demoteSelf(principal(1, Role.USER)), HttpStatus.FORBIDDEN);
        assertThat(service.demoteSelf(principal(1, Role.ADMIN))).isEqualTo(Role.USER);
        verify(accounts).updateRole(1, Role.USER);

        when(accounts.lockSuperadmins()).thenReturn(List.of(1L));
        assertStatus(() -> service.demoteSelf(principal(1, Role.SUPERADMIN)), HttpStatus.CONFLICT);
        when(accounts.lockSuperadmins()).thenReturn(List.of(2L));
        assertStatus(() -> service.demoteSelf(principal(1, Role.SUPERADMIN)), HttpStatus.CONFLICT);
        when(accounts.lockSuperadmins()).thenReturn(List.of(1L, 2L));
        assertThat(service.demoteSelf(principal(1, Role.SUPERADMIN))).isEqualTo(Role.ADMIN);
        verify(accounts).updateRole(1, Role.ADMIN);
    }

    // ---- role changes -----------------------------------------------------------------------

    @Test
    void roleChangeRules() {
        AuthPrincipal root = principal(1, Role.SUPERADMIN);
        when(accounts.findById(2)).thenReturn(Optional.of(account(2, Role.USER, AccountStatus.ACTIVE, "h")));
        when(accounts.findById(3)).thenReturn(Optional.of(account(3, Role.SUPERADMIN, AccountStatus.ACTIVE, "h")));
        when(accounts.findById(4)).thenReturn(Optional.empty());

        assertStatus(() -> service.changeRole(root, 2, null), HttpStatus.BAD_REQUEST);
        assertStatus(() -> service.changeRole(root, 1, Role.ADMIN), HttpStatus.FORBIDDEN);
        assertStatus(() -> service.changeRole(root, 3, Role.ADMIN), HttpStatus.FORBIDDEN);
        assertStatus(() -> service.changeRole(root, 4, Role.ADMIN), HttpStatus.NOT_FOUND);
        assertStatus(() -> service.changeRole(root, 2, Role.USER), HttpStatus.CONFLICT);
        assertStatus(() -> service.changeRole(root, 2, Role.SUPERADMIN), HttpStatus.BAD_REQUEST);

        service.changeRole(root, 2, Role.ADMIN);
        verify(accounts).updateRole(2, Role.ADMIN);
    }
}

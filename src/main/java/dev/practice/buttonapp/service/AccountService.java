package dev.practice.buttonapp.service;

import dev.practice.buttonapp.domain.Account;
import dev.practice.buttonapp.domain.AccountStatus;
import dev.practice.buttonapp.domain.Role;
import dev.practice.buttonapp.error.ApiException;
import dev.practice.buttonapp.error.StoreUnavailableException;
import dev.practice.buttonapp.repository.AccountRepository;
import dev.practice.buttonapp.security.AuthPrincipal;
import dev.practice.buttonapp.store.RedisStore;
import java.util.List;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountService {

    public record Me(long id, String username, Role role, AccountStatus status, long score, String createdAt) {}

    private final AccountRepository accounts;
    private final PasswordEncoder encoder;
    private final RedisStore store;
    private final AuditLog audit;

    public AccountService(AccountRepository accounts, PasswordEncoder encoder, RedisStore store, AuditLog audit) {
        this.accounts = accounts;
        this.encoder = encoder;
        this.store = store;
        this.audit = audit;
    }

    public Me me(AuthPrincipal principal) {
        Account a = accounts.findById(principal.id()).orElseThrow(() -> ApiException.unauthorized("Authentication required"));
        long score = a.score();
        try {
            score = store.getScore(a.id()).orElse(score);
        } catch (StoreUnavailableException e) {
            // Falls back to the last flushed score.
        }
        return new Me(a.id(), a.username(), a.role(), a.status(), score, a.createdAt().toString());
    }

    public List<AccountRepository.UserRow> listUsers(AccountStatus status, Paging paging) {
        return accounts.listByStatus(status, paging.size(), paging.offset());
    }

    public long countUsers(AccountStatus status) {
        return accounts.countByStatus(status);
    }

    /** Self-service change. Needs Redis so the new token version takes effect everywhere immediately. */
    @Transactional
    public void changeOwnPassword(AuthPrincipal principal, String currentPassword, String newPassword) {
        Account a = accounts.findById(principal.id()).orElseThrow(() -> ApiException.unauthorized("Authentication required"));
        if (!PasswordRules.fitsBcrypt(currentPassword)
                || !encoder.matches(currentPassword, a.passwordHash())
        ) {
            throw ApiException.badRequest("Current password is incorrect");
        }
        PasswordRules.validate(newPassword);
        long version = accounts.updatePasswordAndBumpVersion(a.id(), encoder.encode(newPassword));
        store.setTokenVersion(a.id(), version);
        audit.record("password_changed", a.id(), a.username(), a.id(), a.username(), null);
    }

    /** Superadmin reset of a non-superadmin account (active or frozen). */
    @Transactional
    public void resetPassword(AuthPrincipal actor, long targetId, String newPassword) {
        Account target = accounts.findById(targetId).orElseThrow(() -> ApiException.notFound("Account not found"));
        if (target.role() == Role.SUPERADMIN) {
            throw ApiException.forbidden("A Superadmin password cannot be reset by another account");
        }
        PasswordRules.validate(newPassword);
        long version = accounts.updatePasswordAndBumpVersion(target.id(), encoder.encode(newPassword));
        store.setTokenVersion(target.id(), version);
        audit.record("password_reset", actor.id(), actor.username(), target.id(), target.username(), null);
    }

    @Transactional
    public void freeze(AuthPrincipal actor, long targetId) {
        Account target = requireLowerTier(actor, targetId, "freeze");
        if (target.status() == AccountStatus.FROZEN) {
            throw ApiException.conflict("Account is already frozen");
        }
        accounts.updateStatus(target.id(), AccountStatus.FROZEN);
        audit.record("account_frozen", actor.id(), actor.username(), target.id(), target.username(), null);
    }

    @Transactional
    public void unfreeze(AuthPrincipal actor, long targetId) {
        Account target = requireLowerTier(actor, targetId, "unfreeze");
        if (target.status() == AccountStatus.ACTIVE) {
            throw ApiException.conflict("Account is not frozen");
        }
        accounts.updateStatus(target.id(), AccountStatus.ACTIVE);
        audit.record("account_unfrozen", actor.id(), actor.username(), target.id(), target.username(), null);
    }

    private Account requireLowerTier(AuthPrincipal actor, long targetId, String verb) {
        Account target = accounts.findById(targetId).orElseThrow(() -> ApiException.notFound("Account not found"));
        if (!actor.role().isHigherThan(target.role())) {
            throw ApiException.forbidden("You can only " + verb + " accounts in a lower tier");
        }
        return target;
    }

    /** Demote the caller one tier. The last active Superadmin is refused; decided atomically in PostgreSQL. */
    @Transactional
    public Role demoteSelf(AuthPrincipal actor) {
        if (actor.role() == Role.USER) {
            throw ApiException.forbidden("Users cannot be demoted");
        }
        if (actor.role() == Role.ADMIN) {
            accounts.updateRole(actor.id(), Role.USER);
            audit.record("role_changed", actor.id(), actor.username(), actor.id(), actor.username(), "ADMIN->USER");
            return Role.USER;
        }
        // Lock every active Superadmin row in id order, then decide. Concurrent self-demotions queue on the
        // locks, and the loser re-evaluates against the winner's committed result.
        List<Long> activeSuperadmins = accounts.lockSuperadmins();
        if (!activeSuperadmins.contains(actor.id())) {
            throw ApiException.conflict("Account is no longer a Superadmin");
        }
        if (activeSuperadmins.stream().noneMatch(id -> id != actor.id())) {
            throw ApiException.conflict("The last Superadmin cannot be demoted");
        }
        accounts.updateRole(actor.id(), Role.ADMIN);
        audit.record("role_changed", actor.id(), actor.username(), actor.id(), actor.username(), "SUPERADMIN->ADMIN");
        return Role.ADMIN;
    }

    /** Superadmin: move a non-superadmin exactly one tier up or down. */
    @Transactional
    public void changeRole(AuthPrincipal actor, long targetId, Role newRole) {
        if (newRole == null) {
            throw ApiException.badRequest("role is required");
        }
        if (targetId == actor.id()) {
            throw ApiException.forbidden("Use POST /api/v1/me/demote to change your own role");
        }
        Account target = accounts.findById(targetId).orElseThrow(() -> ApiException.notFound("Account not found"));
        if (target.role() == Role.SUPERADMIN) {
            throw ApiException.forbidden("A Superadmin's role cannot be changed by another account");
        }
        if (newRole == target.role()) {
            throw ApiException.conflict("Account already has that role");
        }
        if (Math.abs(newRole.ordinal() - target.role().ordinal()) != 1) {
            throw ApiException.badRequest("Roles change one tier at a time");
        }
        accounts.updateRole(target.id(), newRole);
        audit.record(
            "role_changed",
            actor.id(),
            actor.username(),
            target.id(),
            target.username(),
            target.role() + "->" + newRole
        );
    }
}

package dev.practice.buttonapp.service;

import dev.practice.buttonapp.domain.RegistrationRequest;
import dev.practice.buttonapp.domain.RegistrationStatus;
import dev.practice.buttonapp.domain.Role;
import dev.practice.buttonapp.error.ApiException;
import dev.practice.buttonapp.repository.AccountRepository;
import dev.practice.buttonapp.repository.RegistrationRepository;
import dev.practice.buttonapp.security.AuthPrincipal;
import java.util.List;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RegistrationService {

    private final RegistrationRepository registrations;
    private final AccountRepository accounts;
    private final AuditLog audit;

    public RegistrationService(RegistrationRepository registrations, AccountRepository accounts, AuditLog audit) {
        this.registrations = registrations;
        this.accounts = accounts;
        this.audit = audit;
    }

    public List<RegistrationRequest> listPending(Paging paging) {
        return registrations.listPending(paging.size(), paging.offset());
    }

    @Transactional
    public long approve(long requestId, AuthPrincipal actor) {
        RegistrationRequest req = registrations.findById(requestId)
                .orElseThrow(() -> ApiException.notFound("Registration request not found"));
        if (!registrations.decide(requestId, RegistrationStatus.APPROVED, actor.id())) {
            throw ApiException.conflict("Registration request has already been decided");
        }
        long accountId;
        try {
            accountId = accounts.insert(
                    req.username(), UsernameRules.key(UsernameRules.normalize(req.username())), req.passwordHash(), Role.USER);
        } catch (DuplicateKeyException e) {
            throw ApiException.conflict("An account with this username already exists");
        }
        audit.record("registration_approved", actor.id(), actor.username(), accountId, req.username(), null);
        return accountId;
    }

    @Transactional
    public void reject(long requestId, AuthPrincipal actor) {
        RegistrationRequest req = registrations.findById(requestId)
                .orElseThrow(() -> ApiException.notFound("Registration request not found"));
        if (!registrations.decide(requestId, RegistrationStatus.REJECTED, actor.id())) {
            throw ApiException.conflict("Registration request has already been decided");
        }
        audit.record("registration_rejected", actor.id(), actor.username(), requestId, req.username(), null);
    }
}

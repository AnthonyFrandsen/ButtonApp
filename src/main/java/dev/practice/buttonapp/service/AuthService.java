package dev.practice.buttonapp.service;

import dev.practice.buttonapp.config.AppProperties;
import dev.practice.buttonapp.domain.Account;
import dev.practice.buttonapp.domain.AccountStatus;
import dev.practice.buttonapp.domain.RegistrationStatus;
import dev.practice.buttonapp.error.ApiException;
import dev.practice.buttonapp.error.StoreUnavailableException;
import dev.practice.buttonapp.repository.AccountRepository;
import dev.practice.buttonapp.repository.RegistrationRepository;
import dev.practice.buttonapp.security.JwtService;
import dev.practice.buttonapp.store.RedisStore;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class AuthService {

    public record Registered(long id, String username) {}

    public record LoginResult(String token, long expiresInSeconds) {}

    static final String GENERIC_LOGIN_FAILURE = "Invalid username or password";

    private final AccountRepository accounts;
    private final RegistrationRepository registrations;
    private final PasswordEncoder encoder;
    private final JwtService jwt;
    private final RedisStore store;
    private final AppProperties props;
    private final String dummyHash;

    public AuthService(
            AccountRepository accounts,
            RegistrationRepository registrations,
            PasswordEncoder encoder,
            JwtService jwt,
            RedisStore store,
            AppProperties props) {
        this.accounts = accounts;
        this.registrations = registrations;
        this.encoder = encoder;
        this.jwt = jwt;
        this.store = store;
        this.props = props;
        // Compared against when the username is unknown, so response time does not reveal which names exist.
        this.dummyHash = encoder.encode("not-a-real-password");
    }

    public Registered register(String rawUsername, String password) {
        String username = UsernameRules.validated(rawUsername);
        PasswordRules.validate(password);
        String key = UsernameRules.key(username);

        throwIfTaken(key);
        String hash = encoder.encode(password);
        try {
            long id = registrations.insert(username, key, hash);
            return new Registered(id, username);
        } catch (DuplicateKeyException e) {
            throwIfTaken(key);
            throw ApiException.conflict("Username is already taken");
        }
    }

    private void throwIfTaken(String key) {
        Optional<RegistrationStatus> existing = registrations.findStatusByUsernameKey(key);
        if (existing.isPresent()) {
            if (existing.get() == RegistrationStatus.REJECTED) {
                throw ApiException.conflict("Username was previously rejected");
            }
            throw ApiException.conflict("Username is already taken");
        }
        if (accounts.existsByUsernameKey(key)) {
            throw ApiException.conflict("Username is already taken");
        }
    }

    public LoginResult login(String rawUsername, String password) {
        String key = UsernameRules.key(UsernameRules.normalize(rawUsername));
        Optional<Account> found = accounts.findByUsernameKey(key);
        String hash = found.map(Account::passwordHash).orElse(dummyHash);

        boolean passwordOk = password != null && PasswordRules.fitsBcrypt(password) && encoder.matches(password, hash);
        if (!passwordOk || found.isEmpty() || found.get().status() != AccountStatus.ACTIVE) {
            throw ApiException.unauthorized(GENERIC_LOGIN_FAILURE);
        }
        Account account = found.get();
        accounts.updateLastLogin(account.id());
        try {
            store.load(account);
        } catch (StoreUnavailableException e) {
            // Authentication falls back to PostgreSQL while Redis is down.
        }
        return new LoginResult(jwt.issue(account.id(), account.tokenVersion()), props.jwt().ttl().toSeconds());
    }
}

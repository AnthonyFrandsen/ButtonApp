package dev.practice.buttonapp.security;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import dev.practice.buttonapp.config.AppProperties;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Component;

/** Issues and parses HS256 tokens that carry only the account id (sub) and token version (tv). */
@Component
public class JwtService {

    public record Claims(long accountId, long tokenVersion, Instant expiresAt) {}

    private final JwtEncoder encoder;
    private final JwtDecoder decoder;
    private final Duration ttl;

    public JwtService(AppProperties props) {
        String secret = props.jwt().secret();
        byte[] bytes = secret == null ? new byte[0] : secret.getBytes(StandardCharsets.UTF_8);
        if (bytes.length < 32) {
            throw new IllegalStateException("JWT_SECRET must be set and at least 32 bytes long");
        }
        SecretKey key = new SecretKeySpec(bytes, "HmacSHA256");
        this.encoder = new NimbusJwtEncoder(new ImmutableSecret<>(key));
        NimbusJwtDecoder nimbus =
                NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
        // No clock skew: an expired token is expired.
        nimbus.setJwtValidator(new DelegatingOAuth2TokenValidator<>(new JwtTimestampValidator(Duration.ZERO)));
        this.decoder = nimbus;
        this.ttl = props.jwt().ttl();
    }

    public String issue(long accountId, long tokenVersion) {
        return issue(accountId, tokenVersion, ttl);
    }

    /** Overload with an explicit lifetime, used by tests to mint tokens already inside the renewal window. */
    public String issue(long accountId, long tokenVersion, Duration lifetime) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
            .subject(Long.toString(accountId))
            .issuedAt(now)
            .expiresAt(now.plus(lifetime))
            .claim("tv", tokenVersion)
            .build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }

    /** Empty for any malformed, badly signed or expired token. */
    public Optional<Claims> parse(String token) {
        try {
            Jwt jwt = decoder.decode(token);
            Object tv = jwt.getClaim("tv");
            if (!(tv instanceof Number n) || jwt.getSubject() == null || jwt.getExpiresAt() == null) {
                return Optional.empty();
            }
            return Optional.of(new Claims(Long.parseLong(jwt.getSubject()), n.longValue(), jwt.getExpiresAt()));
        } catch (JwtException | NumberFormatException e) {
            return Optional.empty();
        }
    }
}

package dev.practice.buttonapp.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;

/** 401 for missing, malformed, expired or superseded tokens. */
public class ProblemAuthenticationEntryPoint implements AuthenticationEntryPoint {
    @Override
    public void commence(
        HttpServletRequest req,
        HttpServletResponse res,
        AuthenticationException ex
    ) throws IOException {
        res.setHeader("WWW-Authenticate", "Bearer");
        ProblemResponses.write(res, 401, "Unauthorized", "Authentication required");
    }
}

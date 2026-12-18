package dev.practice.buttonapp.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.access.AccessDeniedHandler;

/** 403 for frozen accounts and insufficient permissions. */
public class ProblemAccessDeniedHandler implements AccessDeniedHandler {
    @Override
    public void handle(
        HttpServletRequest req,
        HttpServletResponse res,
        AccessDeniedException ex
    ) throws IOException {
        ProblemResponses.write(res, 403, "Forbidden", "Access denied");
    }
}

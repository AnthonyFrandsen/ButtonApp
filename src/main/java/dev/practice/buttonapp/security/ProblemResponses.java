package dev.practice.buttonapp.security;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** Hand-built RFC 9457 bodies for errors raised inside the security filter chain. */
final class ProblemResponses {

    private ProblemResponses() {}

    static void write(
        HttpServletResponse res,
        int status,
        String title,
        String detail
    ) throws IOException {
        res.setStatus(status);
        res.setContentType("application/problem+json");
        res.setCharacterEncoding(StandardCharsets.UTF_8.name());
        String body = "{\"type\":\"about:blank\",\"title\":\"" + title + "\",\"status\":" + status
                + ",\"detail\":\"" + detail + "\"}";
        res.getWriter().write(body);
    }
}

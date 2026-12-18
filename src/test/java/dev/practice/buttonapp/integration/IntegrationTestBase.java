package dev.practice.buttonapp.integration;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;

import com.jayway.jsonpath.JsonPath;
import dev.practice.buttonapp.domain.Account;
import dev.practice.buttonapp.domain.Role;
import dev.practice.buttonapp.repository.AccountRepository;
import dev.practice.buttonapp.security.JwtService;
import dev.practice.buttonapp.service.PerfectRoller;
import dev.practice.buttonapp.service.SuperadminSeeder;
import dev.practice.buttonapp.service.UsernameRules;
import dev.practice.buttonapp.store.CacheFlusher;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** Real PostgreSQL and Redis (Testcontainers) shared by every integration test class. */
@SpringBootTest
@Import(IntegrationTestBase.TestBeans.class)
public abstract class IntegrationTestBase {

    protected static final String PASSWORD = "correct horse battery";
    protected static final String ROOT_NAME = "Root Admin";
    protected static final String ROOT_PASSWORD = "root password 12345";

    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17");
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7").withExposedPorts(6379);

    static {
        POSTGRES.start();
        REDIS.start();
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        r.add("spring.datasource.username", POSTGRES::getUsername);
        r.add("spring.datasource.password", POSTGRES::getPassword);
        r.add("spring.data.redis.host", REDIS::getHost);
        r.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        r.add("app.jwt.secret", () -> "integration-test-secret-integration-test-secret");
        r.add("app.superadmin.username", () -> ROOT_NAME);
        r.add("app.superadmin.password", () -> ROOT_PASSWORD);
        r.add("app.security.bcrypt-strength", () -> "4");
        r.add("app.button.cooldown", () -> "1500ms");
        r.add("app.cache.flush-interval", () -> "1h"); // tests flush explicitly
        r.add("app.report.score-interval", () -> "1h"); // tests call report() explicitly
        r.add("app.unavailable-retry-after", () -> "5s");
    }

    /** Deterministic random source: the value {@link #next} is what the button becomes after each press. */
    public static class ControllableRoller implements PerfectRoller {
        public volatile boolean next = false;

        @Override
        public boolean roll() {
            return next;
        }
    }

    @TestConfiguration
    static class TestBeans {
        @Bean
        @Primary
        ControllableRoller controllableRoller() {
            return new ControllableRoller();
        }
    }

    @Autowired protected WebApplicationContext wac;
    @Autowired protected JdbcTemplate jdbc;
    @Autowired protected StringRedisTemplate redis;
    @Autowired protected AccountRepository accounts;
    @Autowired protected PasswordEncoder encoder;
    @Autowired protected JwtService jwt;
    @Autowired protected ControllableRoller roller;
    @Autowired protected SuperadminSeeder seeder;
    @Autowired protected CacheFlusher flusher;

    protected MockMvc mvc;
    protected long rootId;

    @BeforeEach
    void resetState() {
        mvc = MockMvcBuilders.webAppContextSetup(wac).apply(springSecurity()).build();
        redis.execute((org.springframework.data.redis.core.RedisCallback<Object>) c -> {
            c.serverCommands().flushAll();
            return null;
        });
        jdbc.execute("TRUNCATE accounts, registration_requests RESTART IDENTITY CASCADE");
        jdbc.update("UPDATE button_state SET perfect = FALSE");
        roller.next = false;
        seeder.run(null);
        rootId = accounts.findByUsernameKey(UsernameRules.key(ROOT_NAME)).orElseThrow().id();
    }

    // ---- helpers ----------------------------------------------------------------------------

    protected ResultActions perform(String method, String url, String token, String body) throws Exception {
        MockHttpServletRequestBuilder b = MockMvcRequestBuilders.request(HttpMethod.valueOf(method), url);
        if (token != null) {
            b.header("Authorization", "Bearer " + token);
        }
        if (body != null) {
            b.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return mvc.perform(b);
    }

    protected ResultActions get(String url, String token) throws Exception {
        return perform("GET", url, token, null);
    }

    protected ResultActions post(String url, String token, String body) throws Exception {
        return perform("POST", url, token, body);
    }

    protected ResultActions put(String url, String token, String body) throws Exception {
        return perform("PUT", url, token, body);
    }

    /** Inserts an active account directly (skipping the registration flow) and returns its id. */
    protected long createAccount(String username, Role role) {
        String name = UsernameRules.validated(username);
        return accounts.insert(name, UsernameRules.key(name), encoder.encode(PASSWORD), role);
    }

    /** A valid token for the account's current token version. */
    protected String tokenFor(long accountId) {
        Account a = accounts.findById(accountId).orElseThrow();
        return jwt.issue(a.id(), a.tokenVersion());
    }

    protected String rootToken() {
        return tokenFor(rootId);
    }

    protected static String json(String... keyValues) {
        StringBuilder sb = new StringBuilder("{");
        for (int i = 0; i < keyValues.length; i += 2) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append('"').append(keyValues[i]).append("\":\"").append(keyValues[i + 1]).append('"');
        }
        return sb.append('}').toString();
    }

    protected static String read(ResultActions result, String jsonPath) throws Exception {
        String body = result.andReturn().getResponse().getContentAsString();
        Object value = JsonPath.read(body, jsonPath);
        return String.valueOf(value);
    }

    protected void setButtonPerfect(boolean perfect) {
        redis.opsForHash().put("button:state", "perfect", perfect ? "1" : "0");
    }
}

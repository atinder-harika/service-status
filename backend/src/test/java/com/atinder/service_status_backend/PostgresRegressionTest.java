package com.atinder.service_status_backend;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.ServerSocket;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.atinder.service_status_backend.model.MonitoredService;
import com.atinder.service_status_backend.repository.ServiceRepository;
import com.atinder.service_status_backend.service.HealthCheckService;
import com.fasterxml.jackson.databind.JsonNode;

/** One test per bug fixed in Nov-Dec 2026, on the prod profile and a real PostgreSQL. */
@Testcontainers
@ActiveProfiles("prod")
@ExtendWith(OutputCaptureExtension.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "JWT_SECRET=test-secret-that-is-at-least-32-bytes-long",
    "ADMIN_PASSWORD=correct-horse",
    "CHECK_INTERVAL_MS=3600000",
    "logging.level.com.atinder.service_status_backend.service=DEBUG"
})
class PostgresRegressionTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:18-alpine");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry r) {
        r.add("DATABASE_URL", POSTGRES::getJdbcUrl);
        r.add("DB_USER", POSTGRES::getUsername);
        r.add("DB_PASSWORD", POSTGRES::getPassword);
    }

    @Autowired TestRestTemplate http;
    @Autowired ServiceRepository repo;
    @Autowired HealthCheckService checks;

    /**
     * The 5 s reactive timeout raced the 5 s socket timeout, and the losing error flooded the logs as onErrorDropped.
     * The race itself needs a long soak to show, so this checks the rule that prevents it: the socket timeout fires first.
     */
    @Test
    void socketTimeoutEndsAHangingCheckBeforeTheBackstop(CapturedOutput output) throws Exception {
        repo.deleteAll();
        // Accepts the connection but never answers.
        try (ServerSocket silent = new ServerSocket(0, 100)) {
            repo.save(new MonitoredService("silent", "http://127.0.0.1:" + silent.getLocalPort(), "HTTP", "Unknown"));
            checks.checkAllServices();
        }
        assertThat(repo.findByName("silent").orElseThrow().getCurrentStatus()).isEqualTo("Down");
        assertThat(output).contains("ReadTimeoutException").doesNotContain("onErrorDropped");
    }

    /** The URL pattern had an illegal escape. It must accept http(s) and nothing else. */
    @Test
    void urlPatternAcceptsOnlyHttpUrls() {
        repo.deleteAll();
        assertThat(add("https", "https://example.com/health?x=1")).isEqualTo(HttpStatus.CREATED);
        assertThat(add("http", "http://example.com")).isEqualTo(HttpStatus.CREATED);
        assertThat(add("file", "file:///etc/passwd")).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(add("spaces", "https://exa mple.com")).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(repo.findAll()).extracting(MonitoredService::getName).containsExactlyInAnyOrder("https", "http");
    }

    private HttpStatusCode add(String name, String url) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(http.postForObject("/api/auth/token",
            Map.of("username", "admin", "password", "correct-horse"), JsonNode.class).get("access_token").asText());
        return http.postForEntity("/api/services",
            new HttpEntity<>(Map.of("name", name, "url", url), headers), String.class).getStatusCode();
    }
}

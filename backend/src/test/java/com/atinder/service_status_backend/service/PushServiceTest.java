package com.atinder.service_status_backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.InetSocketAddress;
import java.net.URI;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.util.Base64URL;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;

/** Against a real PostgreSQL and a local stand-in for a browser's push server. */
@Testcontainers
class PushServiceTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:18-alpine");

    @Test
    void signsMessagesAndForgetsBrowsersThatAreGone() throws Exception {
        var source = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(source).load().migrate();
        var db = JdbcClient.create(source);
        var push = new PushService(db);
        assertThat(new PushService(db).publicKey()).as("same key after a restart").isEqualTo(push.publicKey());

        var status = new AtomicInteger(201);
        var auth = new AtomicReference<String>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", call -> {
            auth.set(call.getRequestHeaders().getFirst("Authorization"));
            call.sendResponseHeaders(status.get(), -1);
            call.close();
        });
        server.start();
        try {
            String origin = "http://127.0.0.1:" + server.getAddress().getPort();
            URI endpoint = URI.create(origin + "/browser");
            db.sql("INSERT INTO push_subscriptions (endpoint) VALUES (?)").param(endpoint.toString()).update();

            assertThat(push.send(endpoint)).isTrue();
            var jwt = SignedJWT.parse(auth.get().replaceAll("vapid t=(.*), k=.*", "$1"));
            byte[] point = Base64.getUrlDecoder().decode(push.publicKey());
            var publicKey = new ECKey.Builder(Curve.P_256, Base64URL.encode(java.util.Arrays.copyOfRange(point, 1, 33)),
                Base64URL.encode(java.util.Arrays.copyOfRange(point, 33, 65))).build();
            assertThat(jwt.verify(new ECDSAVerifier(publicKey))).isTrue();
            assertThat(jwt.getJWTClaimsSet().getAudience()).containsExactly(origin);

            status.set(500);
            assertThat(push.send(endpoint)).isFalse();
            assertThat(subscriptions(db)).as("a hiccup keeps the subscription").isEqualTo(1);
            status.set(410);
            assertThat(push.send(endpoint)).isFalse();
            assertThat(subscriptions(db)).isZero();
        } finally {
            server.stop(0);
        }

        for (String bad : new String[] {null, "", "not a url", "http://fcm.googleapis.com/x", "https://evil.example/x",
            "https://fcm.googleapis.com.evil.example/x", "https://fcm.googleapis.com:8443/x", "https://127.0.0.1/x",
            "https://evil.example#.push.apple.com", "https://a@fcm.googleapis.com/x"}) {
            assertThatThrownBy(() -> push.subscribe(bad)).as("%s", bad)
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("Not a push address");
        }
    }

    private static int subscriptions(JdbcClient db) {
        return db.sql("SELECT count(*) FROM push_subscriptions").query(Integer.class).single();
    }
}

package com.atinder.service_status_backend.service;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.concurrent.locks.LockSupport;
import java.util.regex.Pattern;

import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

import lombok.extern.slf4j.Slf4j;

/**
 * Web Push alerts. The messages are empty on purpose: the browser's service worker wakes up and asks the API
 * what is down. So nothing needs encrypting, and the news is fresh when it's shown.
 */
@Slf4j
@Service
public class PushService {

    private static final int MAX_SUBSCRIPTIONS = 500;
    // Anyone can subscribe, so only call the browsers' own push servers, never an address someone made up.
    private static final Pattern PUSH_HOST = Pattern.compile(
        "fcm\\.googleapis\\.com|.+\\.push\\.services\\.mozilla\\.com|.+\\.push\\.apple\\.com|.+\\.notify\\.windows\\.com");

    private final JdbcClient db;
    private final RestClient http;
    private ECKey key;

    public PushService(JdbcClient db) {
        this.db = db;
        var requests = new JdkClientHttpRequestFactory();
        requests.setReadTimeout(Duration.ofSeconds(10));
        this.http = RestClient.builder().requestFactory(requests).build();
    }

    /** The public half, in the form browsers expect: an uncompressed P-256 point. */
    public String publicKey() {
        byte[] point = new byte[65];
        point[0] = 4;
        System.arraycopy(key().getX().decode(), 0, point, 1, 32);
        System.arraycopy(key().getY().decode(), 0, point, 33, 32);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(point);
    }

    /** Sends a first message right away, so a made-up address is refused and the user sees that alerts work. */
    public void subscribe(String endpoint) {
        URI uri = pushAddress(endpoint);
        if (db.sql("SELECT count(*) FROM push_subscriptions").query(Integer.class).single() >= MAX_SUBSCRIPTIONS) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Too many subscriptions");
        }
        // Google answers 410 for the first seconds of a new subscription: up to 8 s when measured.
        for (int attempt = 1; !send(uri); attempt++) {
            if (attempt == 10) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The push server refused this subscription");
            }
            LockSupport.parkNanos(Duration.ofSeconds(2).toNanos());
        }
        db.sql("INSERT INTO push_subscriptions (endpoint) VALUES (?) ON CONFLICT DO NOTHING").param(endpoint).update();
    }

    public void unsubscribe(String endpoint) {
        db.sql("DELETE FROM push_subscriptions WHERE endpoint = ?").param(endpoint).update();
    }

    public void alertEveryone() {
        db.sql("SELECT endpoint FROM push_subscriptions").query(String.class).list()
            .forEach(endpoint -> Thread.startVirtualThread(() -> send(URI.create(endpoint))));
    }

    /** False when the push server says no. A browser that is gone for good (404, 410) is forgotten. */
    boolean send(URI endpoint) {
        try {
            int status = http.post().uri(endpoint)
                .header("TTL", "3600")
                .header("Urgency", "high")
                .header("Authorization", "vapid t=" + token(endpoint) + ", k=" + publicKey())
                .exchange((request, response) -> response.getStatusCode().value());
            if (status == 404 || status == 410) unsubscribe(endpoint.toString());
            if (status >= 300) log.warn("Push to {} answered {}", endpoint.getHost(), status);
            return status < 300;
        } catch (Exception e) {
            log.warn("Push to {} failed: {}", endpoint.getHost(), e.toString());
            return false;
        }
    }

    private static URI pushAddress(String endpoint) {
        try {
            URI uri = URI.create(endpoint);
            if (endpoint.length() <= 1024 && "https".equals(uri.getScheme()) && uri.getPort() == -1
                && uri.getUserInfo() == null && PUSH_HOST.matcher(uri.getHost()).matches()) return uri;
        } catch (IllegalArgumentException | NullPointerException e) {
            // Not a URL, or one without a host: refused below.
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Not a push address");
    }

    private String token(URI endpoint) throws JOSEException {
        var jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.ES256), new JWTClaimsSet.Builder()
            .audience(endpoint.getScheme() + "://" + endpoint.getAuthority())
            .expirationTime(Date.from(Instant.now().plus(Duration.ofHours(12))))
            .subject("https://status.atinder.dev")
            .build());
        jwt.sign(new ECDSASigner(key()));
        return jwt.serialize();
    }

    private synchronized ECKey key() {
        try {
            if (key == null) {
                // If two backends start at once, the first insert wins and both read the same key.
                db.sql("INSERT INTO push_key (id, jwk) VALUES (1, ?) ON CONFLICT DO NOTHING")
                    .param(new ECKeyGenerator(Curve.P_256).generate().toJSONString()).update();
                key = ECKey.parse(db.sql("SELECT jwk FROM push_key").query(String.class).single());
            }
            return key;
        } catch (JOSEException | java.text.ParseException e) {
            throw new IllegalStateException("Could not load the push key", e);
        }
    }
}

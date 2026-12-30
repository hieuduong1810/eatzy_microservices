package com.eatzy.communication.push;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Firebase Cloud Messaging over its HTTP v1 API. Without a service account it stays off. */
@Slf4j
@Component
public class FcmClient {
    public enum Result { SENT, /** The app is gone from the phone. */ GONE, LATER, REFUSED }

    private static final String SCOPE = "https://www.googleapis.com/auth/firebase.messaging";
    private static final ObjectMapper JSON = new ObjectMapper();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final String apiUrl;
    private final Account account;
    private String accessToken;
    private Instant accessTokenEnds = Instant.EPOCH;

    private record Account(String project, String email, PrivateKey key, String tokenUrl) {}

    /** The JSON file of the service account in Base64, so that it fits into one line of .env. */
    public FcmClient(@Value("${fcm.service-account-base64:}") String serviceAccount,
            @Value("${fcm.api-url:https://fcm.googleapis.com}") String apiUrl) {
        this.apiUrl = apiUrl;
        this.account = serviceAccount == null || serviceAccount.isBlank() ? null : read(serviceAccount);
        if (account == null) log.info("Push notifications are off: no Firebase service account");
    }

    public boolean isConfigured() { return account != null; }

    /** Data only: the app itself draws the notification, with the same looks as those it makes while it runs. */
    public Result send(PushQueue.Due due) {
        long secondsLeft = Duration.between(Instant.now(), due.expiresAt()).toSeconds();
        if (secondsLeft <= 0) return Result.REFUSED;
        try {
            byte[] body = JSON.writeValueAsBytes(Map.of("message", Map.of(
                    "token", due.token(),
                    "data", Map.of("id", due.newsId(), "title", due.title(), "body", due.body(), "url", due.url()),
                    "android", Map.of("priority", "HIGH", "ttl", secondsLeft + "s"))));
            HttpResponse<String> response = http.send(HttpRequest.newBuilder(
                            URI.create(apiUrl + "/v1/projects/" + account.project() + "/messages:send"))
                    .timeout(Duration.ofSeconds(10)).header("Authorization", "Bearer " + accessToken())
                    .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofByteArray(body)).build(),
                    HttpResponse.BodyHandlers.ofString());
            return resultOf(response);
        } catch (IOException offline) {
            return Result.LATER;
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            return Result.LATER;
        }
    }

    private Result resultOf(HttpResponse<String> response) {
        int status = response.statusCode();
        if (status == 200) return Result.SENT;
        String code = errorCode(response.body());
        if (status == 404 || "UNREGISTERED".equals(code) || "SENDER_ID_MISMATCH".equals(code)) return Result.GONE;
        if (status == 401) synchronized (this) { accessTokenEnds = Instant.EPOCH; }
        if (status == 401 || status == 429 || status >= 500) return Result.LATER;
        log.warn("Firebase refused a push: status={}, code={}", status, code);
        return Result.REFUSED;
    }

    private static String errorCode(String body) {
        try {
            for (JsonNode detail : JSON.readTree(body).path("error").path("details"))
                if (detail.hasNonNull("errorCode")) return detail.get("errorCode").asText();
        } catch (IOException notJson) {
            // Said by the status alone
        }
        return "";
    }

    private synchronized String accessToken() throws IOException, InterruptedException {
        Instant now = Instant.now();
        if (now.isBefore(accessTokenEnds)) return accessToken;
        String form = "grant_type=" + URLEncoder.encode("urn:ietf:params:oauth:grant-type:jwt-bearer", StandardCharsets.UTF_8)
                + "&assertion=" + assertion(now);
        HttpResponse<String> response = http.send(HttpRequest.newBuilder(URI.create(account.tokenUrl()))
                .timeout(Duration.ofSeconds(10)).header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form)).build(), HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) throw new IOException("Google refused the service account: " + response.statusCode());
        JsonNode answer = JSON.readTree(response.body());
        accessToken = answer.path("access_token").asText();
        accessTokenEnds = now.plusSeconds(Math.max(60, answer.path("expires_in").asLong(3600) - 300));
        return accessToken;
    }

    private String assertion(Instant now) throws IOException {
        try {
            SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), new JWTClaimsSet.Builder()
                    .issuer(account.email()).audience(account.tokenUrl()).claim("scope", SCOPE)
                    .issueTime(Date.from(now)).expirationTime(Date.from(now.plusSeconds(3600))).build());
            jwt.sign(new RSASSASigner(account.key()));
            return jwt.serialize();
        } catch (com.nimbusds.jose.JOSEException failure) {
            throw new IOException("Cannot sign for Google", failure);
        }
    }

    private static Account read(String base64) {
        try {
            JsonNode file = JSON.readTree(Base64.getMimeDecoder().decode(base64.trim()));
            String pem = file.path("private_key").asText().replaceAll("-----[A-Z ]+-----", "").replaceAll("\\s", "");
            PrivateKey key = KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(pem)));
            String project = file.path("project_id").asText();
            String email = file.path("client_email").asText();
            if (project.isBlank() || email.isBlank()) throw new IllegalArgumentException("incomplete");
            return new Account(project, email, key, file.path("token_uri").asText("https://oauth2.googleapis.com/token"));
        } catch (Exception invalid) {
            // Never with the cause: it could quote the key
            throw new IllegalStateException("FCM_SERVICE_ACCOUNT_BASE64 is not a Firebase service account in Base64");
        }
    }
}

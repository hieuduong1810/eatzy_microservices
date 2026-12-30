package com.eatzy.communication.push;

import static org.assertj.core.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.KeyPairGenerator;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.*;

/** Against a server on this computer: nothing goes to Google. */
class FcmClientTest {
    static final ObjectMapper JSON = new ObjectMapper();
    HttpServer server;
    FcmClient client;
    int status = 200;
    String answer = "{}";
    int tokens;
    JsonNode message;
    String authorization;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        String url = "http://127.0.0.1:" + server.getAddress().getPort();
        server.createContext("/token", exchange -> {
            tokens++;
            byte[] body = "{\"access_token\":\"synthetic\",\"expires_in\":3600}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.createContext("/v1/projects/eatzy-test/messages:send", exchange -> {
            authorization = exchange.getRequestHeaders().getFirst("Authorization");
            message = JSON.readTree(exchange.getRequestBody()).path("message");
            byte[] body = answer.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        var generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        String key = Base64.getMimeEncoder().encodeToString(generator.generateKeyPair().getPrivate().getEncoded());
        String file = JSON.writeValueAsString(Map.of("project_id", "eatzy-test", "client_email", "push@eatzy-test.example",
                "private_key", "-----BEGIN PRIVATE KEY-----\n" + key + "\n-----END PRIVATE KEY-----\n", "token_uri", url + "/token"));
        client = new FcmClient(Base64.getEncoder().encodeToString(file.getBytes(StandardCharsets.UTF_8)), url);
    }

    @AfterEach void stop() { server.stop(0); }

    static PushQueue.Due due(long seconds) {
        return new PushQueue.Due(1, 2, "device-token", "order-1", "Món đã làm xong", "Body", "eatzy-customer://home?order=1",
                Instant.now().plusSeconds(seconds), 0);
    }

    @Test
    void sendsUrgentDataAndKeepsTheAccessToken() {
        assertThat(client.send(due(300))).isEqualTo(FcmClient.Result.SENT);
        assertThat(client.send(due(300))).isEqualTo(FcmClient.Result.SENT);
        assertThat(tokens).isOne();
        assertThat(authorization).isEqualTo("Bearer synthetic");
        assertThat(message.path("token").asText()).isEqualTo("device-token");
        assertThat(message.path("data").path("title").asText()).isEqualTo("Món đã làm xong");
        assertThat(message.path("android").path("priority").asText()).isEqualTo("HIGH");
        assertThat(message.has("notification")).isFalse();
    }

    @Test
    void tellsAGonePhoneFromATroubleThatPasses() {
        status = 404; answer = "{\"error\":{\"details\":[{\"errorCode\":\"UNREGISTERED\"}]}}";
        assertThat(client.send(due(300))).isEqualTo(FcmClient.Result.GONE);
        status = 503; answer = "busy";
        assertThat(client.send(due(300))).isEqualTo(FcmClient.Result.LATER);
        status = 400; answer = "{\"error\":{\"details\":[{\"errorCode\":\"INVALID_ARGUMENT\"}]}}";
        assertThat(client.send(due(300))).isEqualTo(FcmClient.Result.REFUSED);
    }

    @Test
    void isOffWithoutAnAccountAndNeverQuotesABrokenOne() {
        assertThat(new FcmClient("", "http://unused").isConfigured()).isFalse();
        assertThatThrownBy(() -> new FcmClient("c2VjcmV0", "http://unused")).hasMessageNotContaining("secret").hasNoCause();
    }
}

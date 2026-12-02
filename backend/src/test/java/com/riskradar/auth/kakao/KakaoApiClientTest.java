package com.riskradar.auth.kakao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.riskradar.auth.AuthProperties;
import com.riskradar.common.exception.BusinessException;
import com.riskradar.common.exception.ErrorCode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/** 카카오 서버 대신 로컬 HTTP 서버를 띄워 요청 형식과 응답 해석을 확인한다. */
class KakaoApiClientTest {

    private HttpServer server;
    private final AtomicReference<String> tokenRequestBody = new AtomicReference<>();
    private final AtomicReference<String> userAuthHeader = new AtomicReference<>();
    private final AtomicReference<String> unlinkAuthHeader = new AtomicReference<>();
    private final AtomicReference<String> unlinkBody = new AtomicReference<>();
    private volatile int tokenStatus = 200;
    private volatile int unlinkStatus = 200;
    private volatile String userJson = "{\"id\":123,\"kakao_account\":{\"profile\":{\"nickname\":\"홍길동\"}}}";

    @BeforeEach
    void startFakeKakao() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/oauth/token", exchange -> {
            tokenRequestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            respond(exchange, tokenStatus, tokenStatus == 200
                    ? "{\"access_token\":\"kakao-access\",\"token_type\":\"bearer\"}"
                    : "{\"error\":\"invalid_grant\"}");
        });
        server.createContext("/v2/user/me", exchange -> {
            userAuthHeader.set(exchange.getRequestHeaders().getFirst("Authorization"));
            respond(exchange, 200, userJson);
        });
        server.createContext("/v1/user/unlink", exchange -> {
            unlinkAuthHeader.set(exchange.getRequestHeaders().getFirst("Authorization"));
            unlinkBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            respond(exchange, unlinkStatus, unlinkStatus == 200 ? "{\"id\":123}" : "{\"code\":-101}");
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private KakaoApiClient client(String restApiKey, String clientSecret) {
        return client(restApiKey, clientSecret, null);
    }

    private KakaoApiClient client(String restApiKey, String clientSecret, String adminKey) {
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        AuthProperties properties = new AuthProperties(
                new AuthProperties.Jwt("unused", Duration.ofMinutes(30), "riskradar"),
                new AuthProperties.Refresh(Duration.ofDays(14), "refresh_token", "/api/auth", false),
                new AuthProperties.Kakao(restApiKey, clientSecret, "http://localhost:5173/oauth/kakao", adminKey, base, base),
                List.of(),
                new AuthProperties.DevLogin(false));
        return new KakaoApiClient(properties);
    }

    @Test
    void exchangesCodeAndReadsNickname() {
        KakaoUser user = client("rest-key", "secret").fetchUser("auth-code");

        assertThat(user).isEqualTo(new KakaoUser(123L, "홍길동"));
        String form = URLDecoder.decode(tokenRequestBody.get(), StandardCharsets.UTF_8);
        assertThat(form).contains("grant_type=authorization_code", "client_id=rest-key", "code=auth-code",
                "redirect_uri=http://localhost:5173/oauth/kakao", "client_secret=secret");
        assertThat(userAuthHeader.get()).isEqualTo("Bearer kakao-access");
    }

    @Test
    void omitsClientSecretWhenNotConfigured() {
        client("rest-key", null).fetchUser("auth-code");

        assertThat(tokenRequestBody.get()).doesNotContain("client_secret");
    }

    @Test
    void fallsBackToPropertiesNicknameAndAllowsMissingNickname() {
        userJson = "{\"id\":7,\"properties\":{\"nickname\":\"닉\"}}";
        assertThat(client("rest-key", null).fetchUser("c")).isEqualTo(new KakaoUser(7L, "닉"));

        userJson = "{\"id\":8}";
        assertThat(client("rest-key", null).fetchUser("c")).isEqualTo(new KakaoUser(8L, null));
    }

    @Test
    void invalidCodeBecomesKakaoAuthFailed() {
        tokenStatus = 400;

        assertThatThrownBy(() -> client("rest-key", null).fetchUser("bad-code"))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).errorCode())
                .isEqualTo(ErrorCode.KAKAO_AUTH_FAILED);
    }

    @Test
    void missingConfigurationFailsWithoutCallingKakao() {
        assertThatThrownBy(() -> client("", null).fetchUser("c"))
                .isInstanceOf(BusinessException.class);
        assertThat(tokenRequestBody.get()).isNull();
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json;charset=UTF-8");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    @Test
    void unlinkUsesAdminKeyAndMemberId() {
        boolean unlinked = client("rest-key", null, "admin-key").unlink(123L);

        assertThat(unlinked).isTrue();
        assertThat(unlinkAuthHeader.get()).isEqualTo("KakaoAK admin-key");
        assertThat(URLDecoder.decode(unlinkBody.get(), StandardCharsets.UTF_8))
                .contains("target_id_type=user_id", "target_id=123");
    }

    @Test
    void unlinkFailureReturnsFalseWithoutThrowing() {
        unlinkStatus = 400;

        assertThat(client("rest-key", null, "admin-key").unlink(123L)).isFalse();
    }

    @Test
    void unlinkSkipsWhenAdminKeyMissing() {
        assertThat(client("rest-key", null, null).unlink(123L)).isFalse();
        assertThat(unlinkAuthHeader.get()).isNull();  // 카카오를 부르지 않음
    }
}

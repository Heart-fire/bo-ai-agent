package io.github.heartfire.policytong.policy.preparation;

import io.github.heartfire.policytong.policy.document.CorpusFiles;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;

/** 首版使用浏览器凭证隔离；不是账号登录。 */
public final class PreparationIdentity {
    public static final String COOKIE = "policy_workspace";
    private final SecureRandom random = new SecureRandom();

    public String bootstrap(HttpServletRequest request, HttpServletResponse response) {
        String token = token(request);
        if (token == null) {
            byte[] bytes = new byte[32]; random.nextBytes(bytes);
            token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        }
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(COOKIE, token).httpOnly(true)
                .sameSite("Strict").secure(request.isSecure()).path("/api/ai/preparation")
                .maxAge(Duration.ofDays(30)).build().toString());
        return hash(token);
    }

    public String require(HttpServletRequest request) {
        String token = token(request);
        if (token == null) throw new PreparationFailure(401, "WORKSPACE_REQUIRED", "请先打开个人准备空间");
        return hash(token);
    }

    public void requireWrite(HttpServletRequest request) {
        if (!"1".equals(request.getHeader("X-Policy-Request")))
            throw new PreparationFailure(403, "EXPLICIT_REQUEST_REQUIRED", "写入请求缺少确认标记");
    }

    private static String token(HttpServletRequest request) {
        if (request.getCookies() != null) for (var cookie : request.getCookies())
            if (COOKIE.equals(cookie.getName()) && cookie.getValue().matches("[A-Za-z0-9_-]{43}")) return cookie.getValue();
        return null;
    }

    private static String hash(String token) { return CorpusFiles.hash(token.getBytes(StandardCharsets.UTF_8)); }
}

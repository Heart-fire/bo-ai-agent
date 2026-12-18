package io.github.heartfire.policytong.policy.auth;

/** 可向用户解释的登录业务失败。 */
public final class AuthFailure extends RuntimeException {
    private final int status;
    private final String code;

    public AuthFailure(int status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public int status() { return status; }
    public String code() { return code; }
}

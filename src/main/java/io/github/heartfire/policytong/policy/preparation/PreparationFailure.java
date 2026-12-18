package io.github.heartfire.policytong.policy.preparation;

/** 可向用户解释的业务冲突。 */
public final class PreparationFailure extends RuntimeException {
    private final int status;
    private final String code;
    public PreparationFailure(int status, String code, String message) {
        super(message); this.status = status; this.code = code;
    }
    public int status() { return status; }
    public String code() { return code; }
}

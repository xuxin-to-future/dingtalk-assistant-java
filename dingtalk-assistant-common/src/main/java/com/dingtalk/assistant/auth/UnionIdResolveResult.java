package com.dingtalk.assistant.auth;

/** Result of staffId → unionId lookup. */
public final class UnionIdResolveResult {

    private final String unionId;
    private final String errcode;
    private final String errmsg;

    private UnionIdResolveResult(String unionId, String errcode, String errmsg) {
        this.unionId = unionId;
        this.errcode = errcode;
        this.errmsg = errmsg;
    }

    public static UnionIdResolveResult ok(String unionId) {
        return new UnionIdResolveResult(unionId, null, null);
    }

    public static UnionIdResolveResult fail(String errcode, String errmsg) {
        return new UnionIdResolveResult(null, errcode, errmsg);
    }

    public boolean isOk() {
        return unionId != null && !unionId.isEmpty();
    }

    public String getUnionId() {
        return unionId;
    }

    public String getErrcode() {
        return errcode;
    }

    public String getErrmsg() {
        return errmsg;
    }

    public boolean isMissingAppScope() {
        return "60011".equals(errcode);
    }
}

package org.t246osslab.easybuggy4sb.controller;

import java.io.Serializable;

/**
 * The token that the "Keep me logged in" (Remember Me) feature of the login page stores in the
 * {@code rememberMe} cookie. It is serialized, Base64-encoded and written to the cookie on a
 * successful login, and read back the next time the login page is opened so that the login can be
 * restored automatically.
 *
 * <p>To stop an attacker from forging a token for another user, the issuing code signs the user id
 * and the expiry with an HMAC and keeps the signature in {@link #signature}; the reading code
 * recomputes the HMAC and compares it. The signature therefore protects the <em>contents</em> of
 * the token, but it is stored inside the serialized object, so it can only be checked after the
 * cookie has already been deserialized.
 */
public class RememberMeToken implements Serializable {

    private static final long serialVersionUID = 1L;

    private final String userid;

    private final long expiresAt;

    private final byte[] signature;

    public RememberMeToken(String userid, long expiresAt, byte[] signature) {
        this.userid = userid;
        this.expiresAt = expiresAt;
        this.signature = signature;
    }

    public String getUserid() {
        return userid;
    }

    public long getExpiresAt() {
        return expiresAt;
    }

    public byte[] getSignature() {
        return signature;
    }
}

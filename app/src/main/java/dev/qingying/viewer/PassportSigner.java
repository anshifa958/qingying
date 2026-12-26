package dev.qingying.viewer;

/**
 * Optional build-time adapter to a mobile signing SDK provisioned for QingYing.
 * Implementations must be local, must not log or retain the input, and must never
 * forward requests to a third party. Keys remain under the SDK's control.
 */
public interface PassportSigner {
    /** Stable public client identifier. Authenticated sessions are bound to it. */
    String clientId();
    /** Identifier the platform assigned this build, not an Android signing alias. */
    String mobileApp();
    /** Return only the signature of this operation's sorted encoded UTF-8 parameters. */
    String sign(String operation, byte[] parameters) throws Exception;
}

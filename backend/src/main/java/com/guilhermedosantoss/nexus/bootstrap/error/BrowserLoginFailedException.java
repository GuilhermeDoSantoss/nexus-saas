package com.guilhermedosantoss.nexus.bootstrap.error;

import java.io.Serial;
import org.springframework.security.core.AuthenticationException;

/**
 * A browser login that did not establish a session ({@code IAM-02}).
 *
 * <p>Raised by the login failure handler in place of the framework's exception, for two reasons.
 * The framework reports a refused login and a refused bearer token with the same exception type,
 * and the two must not share a response: a refused login says nothing about any token. And the
 * framework's message may quote what the browser sent in the callback (an {@code error_description}
 * of the attacker's choosing), so it must never be published; this exception has a fixed message.
 *
 * <p>The original failure is kept as the cause for server-side diagnosis only.
 */
public final class BrowserLoginFailedException extends AuthenticationException {

  @Serial private static final long serialVersionUID = 1L;

  private final boolean identityProviderUnavailable;

  private BrowserLoginFailedException(boolean identityProviderUnavailable, Throwable cause) {
    super("Browser login failed", cause);
    this.identityProviderUnavailable = identityProviderUnavailable;
  }

  /** The login was refused: invalid state, nonce, code, verifier, ID token or identity. */
  public static BrowserLoginFailedException refused(Throwable cause) {
    return new BrowserLoginFailedException(false, cause);
  }

  /** The identity provider could not be reached to complete the login; retrying may succeed. */
  public static BrowserLoginFailedException identityProviderUnavailable(Throwable cause) {
    return new BrowserLoginFailedException(true, cause);
  }

  boolean isIdentityProviderUnavailable() {
    return identityProviderUnavailable;
  }
}

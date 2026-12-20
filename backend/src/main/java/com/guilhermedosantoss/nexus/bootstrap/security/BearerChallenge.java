package com.guilhermedosantoss.nexus.bootstrap.security;

import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.core.AuthenticationException;

/**
 * The {@code WWW-Authenticate} challenges of the integration API (RFC 6750, section 3).
 *
 * <p>The values are fixed strings on purpose. The challenge Spring Security builds by default
 * copies the decoder's message into {@code error_description} ("Signed JWT rejected: Invalid
 * signature", "Jwt expired at ..."), which tells an attacker which check failed, and adds a {@code
 * resource_metadata} URL derived from the {@code Host} header of the request, which reflects caller
 * input and advertises a document this application does not publish. Only the scheme and the
 * standard error code are sent: that is what OAuth clients act on (for example, refreshing the
 * token on {@code invalid_token}).
 *
 * <p>The classification mirrors the one the global exception handler applies to the body ({@code
 * auth.authentication_required} versus {@code auth.invalid_token}); an integration test asserts
 * that header and body agree for every kind of rejection.
 */
final class BearerChallenge {

  /** The request carried no credential: RFC 6750 asks for the bare scheme, without error code. */
  static final String CREDENTIALS_REQUIRED = "Bearer";

  /** The request carried a token that was refused, whatever the reason. */
  static final String INVALID_TOKEN = "Bearer error=\"invalid_token\"";

  /** The token is valid but does not grant the operation. */
  static final String INSUFFICIENT_SCOPE = "Bearer error=\"insufficient_scope\"";

  private BearerChallenge() {}

  /**
   * Challenge for an authentication failure.
   *
   * @return the header value, or {@code null} when no challenge applies: the credential could not
   *     be checked at all (identity provider unreachable), so the response is a 503 and asking the
   *     client to authenticate again would be wrong
   */
  static String of(AuthenticationException failure) {
    return switch (failure) {
      case AuthenticationServiceException unavailable -> null;
      case InsufficientAuthenticationException anonymous -> CREDENTIALS_REQUIRED;
      case AuthenticationCredentialsNotFoundException anonymous -> CREDENTIALS_REQUIRED;
      default -> INVALID_TOKEN;
    };
  }
}

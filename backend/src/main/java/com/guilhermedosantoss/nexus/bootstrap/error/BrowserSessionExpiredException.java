package com.guilhermedosantoss.nexus.bootstrap.error;

import java.io.Serial;
import org.springframework.security.core.AuthenticationException;

/**
 * A browser session that existed but reached its idle or absolute limit ({@code IAM-06}).
 *
 * <p>Reported apart from a missing session ({@code auth.session_expired} instead of {@code
 * auth.authentication_required}) so the browser client can tell the person why they must sign in
 * again. It reveals nothing an attacker could use: the holder of an expired cookie learns only that
 * the cookie is no longer valid, which any request would show. The message is fixed.
 */
public final class BrowserSessionExpiredException extends AuthenticationException {

  @Serial private static final long serialVersionUID = 1L;

  public BrowserSessionExpiredException() {
    super("Browser session expired");
  }
}

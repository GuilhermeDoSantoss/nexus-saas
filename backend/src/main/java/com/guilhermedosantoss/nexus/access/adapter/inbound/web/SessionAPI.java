package com.guilhermedosantoss.nexus.access.adapter.inbound.web;

import com.guilhermedosantoss.nexus.access.adapter.inbound.security.AuthenticatedBrowserUser;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * Current browser session ({@code IAM-02}, {@code IAM-04}).
 *
 * <p>Served by the browser filter chain, which only lets an authenticated session through; without
 * one the caller receives {@code 401 auth.authentication_required} and starts a login at {@code
 * /oauth2/authorization/keycloak}. The response never contains a token.
 */
public interface SessionAPI {

  /** The signed-in identity of this browser session. */
  @GetMapping(path = "/app/api/v1/session", produces = MediaType.APPLICATION_JSON_VALUE)
  SessionResponse currentSession(@AuthenticationPrincipal AuthenticatedBrowserUser user);
}

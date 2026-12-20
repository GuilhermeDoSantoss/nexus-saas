package com.guilhermedosantoss.nexus.bootstrap.security;

import jakarta.servlet.Filter;
import java.util.List;
import org.springframework.security.web.authentication.AbstractAuthenticationProcessingFilter;
import org.springframework.security.web.authentication.preauth.AbstractPreAuthenticatedProcessingFilter;
import org.springframework.security.web.authentication.rememberme.RememberMeAuthenticationFilter;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import org.springframework.security.web.authentication.www.DigestAuthenticationFilter;
import org.springframework.security.web.csrf.CsrfFilter;

/**
 * Finds filters that authenticate a request with a credential the browser sends on its own, in a
 * filter chain that has no CSRF protection.
 *
 * <p>Covered: every redirect or form based login ({@link AbstractAuthenticationProcessingFilter}:
 * form login, OAuth2 login, SAML), HTTP Basic and Digest (browsers cache and resend them),
 * remember-me cookies and pre-authentication such as client certificates. The bearer token filter
 * is deliberately absent: a page on another site cannot set the {@code Authorization} header.
 *
 * <p>Test support only; never used by production code.
 */
final class BrowserCredentialFilters {

  private BrowserCredentialFilters() {}

  /**
   * Simple names of the browser-credential filters in the chain, or an empty list when the chain
   * has none or is protected by a {@link CsrfFilter}.
   */
  static List<String> violations(List<Filter> filters) {
    if (filters.stream().anyMatch(CsrfFilter.class::isInstance)) {
      return List.of();
    }
    return filters.stream()
        .filter(BrowserCredentialFilters::authenticatesThroughTheBrowser)
        .map(filter -> filter.getClass().getSimpleName())
        .toList();
  }

  private static boolean authenticatesThroughTheBrowser(Filter filter) {
    return filter instanceof AbstractAuthenticationProcessingFilter
        || filter instanceof BasicAuthenticationFilter
        || filter instanceof DigestAuthenticationFilter
        || filter instanceof RememberMeAuthenticationFilter
        || filter instanceof AbstractPreAuthenticatedProcessingFilter;
  }
}

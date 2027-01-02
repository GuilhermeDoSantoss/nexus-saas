package com.guilhermedosantoss.nexus.bootstrap.security;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.Filter;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;

/**
 * Prova que a armadilha de CSRF não é cega: uma cadeia com uma credencial do navegador e sem filtro
 * de CSRF é apontada, e a mesma cadeia com o filtro é aceita.
 */
class BrowserCredentialFiltersTest {

  private static final AuthenticationManager ANY = authentication -> authentication;

  @Test
  void basicAuthenticationWithoutCsrfIsReported() {
    List<Filter> chain = List.of(new BasicAuthenticationFilter(ANY));

    assertThat(BrowserCredentialFilters.violations(chain))
        .containsExactly("BasicAuthenticationFilter");
  }

  @Test
  void formLoginWithoutCsrfIsReported() {
    List<Filter> chain = List.of(new UsernamePasswordAuthenticationFilter(ANY));

    assertThat(BrowserCredentialFilters.violations(chain))
        .containsExactly("UsernamePasswordAuthenticationFilter");
  }

  @Test
  void theSameChainWithCsrfProtectionIsAccepted() {
    List<Filter> chain =
        List.of(
            new CsrfFilter(new HttpSessionCsrfTokenRepository()),
            new UsernamePasswordAuthenticationFilter(ANY));

    assertThat(BrowserCredentialFilters.violations(chain)).isEmpty();
  }
}

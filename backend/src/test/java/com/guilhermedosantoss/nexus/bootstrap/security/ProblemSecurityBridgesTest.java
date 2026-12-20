package com.guilhermedosantoss.nexus.bootstrap.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.ModelAndView;

/**
 * The two bridges between the security filter chain and the MVC exception handler: which challenge
 * each refusal carries, that the exception is handed over unchanged, and that a refusal stays a
 * refusal when nobody renders it.
 *
 * <p>The challenge values are asserted literally. They are public contract for OAuth clients and
 * must never again carry the reason a token was refused; {@code SECRET_REASON} stands for the text
 * a token decoder puts in its exception.
 */
class ProblemSecurityBridgesTest {

  private static final String SECRET_REASON = "Signed JWT rejected: Invalid signature";

  private final MockHttpServletRequest request =
      new MockHttpServletRequest("GET", "/api/v1/anything");
  private final MockHttpServletResponse response = new MockHttpServletResponse();
  private final List<Exception> handedOver = new ArrayList<>();

  /** Stands for the MVC resolver when a handler rendered the failure. */
  private final HandlerExceptionResolver rendering =
      (req, res, handler, failure) -> {
        handedOver.add(failure);
        return new ModelAndView();
      };

  /** Stands for the MVC resolver when no handler took the failure. */
  private final HandlerExceptionResolver notRendering = (req, res, handler, failure) -> null;

  @Test
  void requestWithoutCredentialIsChallengedWithTheBareScheme() throws Exception {
    AuthenticationException anonymous =
        new InsufficientAuthenticationException("Full authentication is required");

    ProblemAuthenticationEntryPoint.bearer(rendering).commence(request, response, anonymous);

    assertThat(response.getHeader("WWW-Authenticate")).isEqualTo("Bearer");
    assertThat(handedOver).containsExactly(anonymous);
  }

  @Test
  void refusedTokenIsChallengedWithoutTheReason() throws Exception {
    List<AuthenticationException> refusals =
        List.of(new InvalidBearerTokenException(SECRET_REASON), new BadCredentialsException("x"));

    for (AuthenticationException refusal : refusals) {
      MockHttpServletResponse eachResponse = new MockHttpServletResponse();

      ProblemAuthenticationEntryPoint.bearer(rendering).commence(request, eachResponse, refusal);

      assertThat(eachResponse.getHeader("WWW-Authenticate"))
          .isEqualTo("Bearer error=\"invalid_token\"");
    }
    assertThat(handedOver).containsExactlyElementsOf(refusals);
  }

  /**
   * A credential that could not be checked is answered with a 503 by the exception handler. Asking
   * the client to authenticate again would make it discard a token that may be perfectly valid.
   */
  @Test
  void credentialThatCouldNotBeCheckedIsNotChallenged() throws Exception {
    ProblemAuthenticationEntryPoint.bearer(rendering)
        .commence(request, response, new AuthenticationServiceException("keys unreachable"));

    assertThat(response.getHeaderNames()).doesNotContain("WWW-Authenticate");
  }

  @Test
  void surfaceWithoutAuthenticationSchemeSendsNoChallenge() throws Exception {
    ProblemAuthenticationEntryPoint.withoutChallenge(rendering)
        .commence(request, response, new InsufficientAuthenticationException("anonymous"));

    assertThat(response.getHeaderNames()).doesNotContain("WWW-Authenticate");
    assertThat(handedOver).hasSize(1);
  }

  @Test
  void deniedOperationIsChallengedAsInsufficientScope() throws Exception {
    AccessDeniedException denied = new AccessDeniedException("scope missing");

    ProblemAccessDeniedHandler.bearer(rendering).handle(request, response, denied);

    assertThat(response.getHeader("WWW-Authenticate"))
        .isEqualTo("Bearer error=\"insufficient_scope\"");
    assertThat(handedOver).containsExactly(denied);
  }

  /**
   * Fail closed. If the resolver renders nothing (a misconfigured or missing handler), the default
   * status of a servlet response is 200: the bridges must turn that into a refusal themselves.
   */
  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void refusalWithoutARenderedBodyIsStillARefusal(boolean authentication) throws Exception {
    if (authentication) {
      ProblemAuthenticationEntryPoint.bearer(notRendering)
          .commence(request, response, new InsufficientAuthenticationException("anonymous"));
      assertThat(response.getStatus()).isEqualTo(401);
    } else {
      ProblemAccessDeniedHandler.bearer(notRendering)
          .handle(request, response, new AccessDeniedException("denied"));
      assertThat(response.getStatus()).isEqualTo(403);
    }
  }
}

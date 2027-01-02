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
 * As duas pontes entre a cadeia de filtros de segurança e o tratador de exceções do MVC: que
 * desafio cada recusa leva, que a exceção é repassada sem mudança e que uma recusa continua sendo
 * uma recusa quando ninguém a responde.
 *
 * <p>Os valores do desafio são conferidos literalmente. São contrato público para clientes OAuth e
 * nunca mais podem levar o motivo da recusa de um token; {@code SECRET_REASON} representa o texto
 * que um decodificador de tokens põe na exceção dele.
 */
class ProblemSecurityBridgesTest {

  private static final String SECRET_REASON = "Signed JWT rejected: Invalid signature";

  private final MockHttpServletRequest request =
      new MockHttpServletRequest("GET", "/api/v1/anything");
  private final MockHttpServletResponse response = new MockHttpServletResponse();
  private final List<Exception> handedOver = new ArrayList<>();

  /** Representa quem resolve exceções no MVC quando alguém respondeu a falha. */
  private final HandlerExceptionResolver rendering =
      (req, res, handler, failure) -> {
        handedOver.add(failure);
        return new ModelAndView();
      };

  /** Representa quem resolve exceções no MVC quando ninguém assumiu a falha. */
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
   * Uma credencial que não pôde ser conferida é respondida com um 503 pelo tratador de exceções.
   * Pedir ao cliente que se autentique de novo o faria descartar um token que pode ser
   * perfeitamente válido.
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
   * Recusa por segurança. Se ninguém responde nada (um tratador mal configurado ou ausente), o
   * status padrão de uma resposta de servlet é 200: as próprias pontes têm de transformar isso numa
   * recusa.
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

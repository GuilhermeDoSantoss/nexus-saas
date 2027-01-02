package com.guilhermedosantoss.nexus.bootstrap.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.time.Duration;
import java.util.Objects;
import org.springframework.security.oauth2.client.web.AuthorizationRequestRepository;
import org.springframework.security.oauth2.client.web.HttpSessionOAuth2AuthorizationRequestRepository;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;

/**
 * Guarda na sessão o pedido de autorização de uma entrada pelo navegador, como o padrão do
 * framework, e limita quanto pode viver uma sessão que só tem uma entrada pendente (SEC-02).
 *
 * <p>Por quê: iniciar uma entrada cria uma sessão no servidor antes de alguém se autenticar. Sem
 * isto, essa sessão viveria o tempo do contêiner, que é o limite absoluto de uma sessão autenticada
 * (8 h), porque o de inatividade só é imposto por {@link BrowserSessionLifetimeFilter} às sessões
 * autenticadas. Toda entrada abandonada, ou iniciada por script, ocuparia memória por oito horas.
 * Com isto, uma sessão que nunca conclui a entrada vence no limite de inatividade (30 min), a mesma
 * tolerância de uma sessão autenticada; o tratador de sucesso da entrada restaura o tempo do
 * contêiner quando a sessão passa a ser autenticada. O limite de frequência dos inícios de entrada
 * restringe quantas sessões assim um endereço consegue criar nesse meio-tempo.
 *
 * <p>Uma sessão já autenticada (alguém que inicia outra entrada com a sessão aberta) mantém o tempo
 * dela: os limites dela cabem ao filtro de duração.
 */
final class PendingLoginRequestRepository
    implements AuthorizationRequestRepository<OAuth2AuthorizationRequest> {

  private final AuthorizationRequestRepository<OAuth2AuthorizationRequest> delegate =
      new HttpSessionOAuth2AuthorizationRequestRepository();
  private final int pendingSeconds;

  /**
   * Cria o repositório.
   *
   * @param pendingLimit quanto tempo uma sessão que só tem uma entrada pendente pode ficar inativa
   */
  PendingLoginRequestRepository(Duration pendingLimit) {
    Objects.requireNonNull(pendingLimit, "pendingLimit");
    if (pendingLimit.isNegative() || pendingLimit.isZero()) {
      throw new IllegalArgumentException("pendingLimit must be positive");
    }
    this.pendingSeconds = Math.toIntExact(pendingLimit.toSeconds());
  }

  @Override
  public OAuth2AuthorizationRequest loadAuthorizationRequest(HttpServletRequest request) {
    return delegate.loadAuthorizationRequest(request);
  }

  @Override
  public void saveAuthorizationRequest(
      OAuth2AuthorizationRequest authorizationRequest,
      HttpServletRequest request,
      HttpServletResponse response) {
    delegate.saveAuthorizationRequest(authorizationRequest, request, response);
    HttpSession session = request.getSession(false);
    if (authorizationRequest != null
        && session != null
        && BrowserSessionStart.of(session) == null) {
      session.setMaxInactiveInterval(pendingSeconds);
    }
  }

  @Override
  public OAuth2AuthorizationRequest removeAuthorizationRequest(
      HttpServletRequest request, HttpServletResponse response) {
    return delegate.removeAuthorizationRequest(request, response);
  }
}

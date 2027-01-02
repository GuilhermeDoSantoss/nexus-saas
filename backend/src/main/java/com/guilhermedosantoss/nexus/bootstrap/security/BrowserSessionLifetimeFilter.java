package com.guilhermedosantoss.nexus.bootstrap.security;

import com.guilhermedosantoss.nexus.bootstrap.error.BrowserSessionExpiredException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * Encerra uma sessão autenticada do navegador que chegou ao limite de inatividade ou ao absoluto
 * ({@code IAM-06}).
 *
 * <p>Roda na cadeia do navegador depois de o contexto de segurança ser carregado da sessão e de os
 * cabeçalhos de segurança estarem postos, e antes de CSRF, saída e autorização. Assim, uma sessão
 * vencida responde {@code 401 auth.session_expired} até a uma requisição de escrita com token CSRF
 * válido, e nenhum controller roda sobre ela. O vencimento invalida a sessão (os tokens guardados
 * nela morrem junto), limpa o contexto de segurança da requisição e manda o navegador descartar o
 * cookie.
 *
 * <p>Só são conferidas as sessões que {@link BrowserSessionStart} marcou na entrada; uma sessão no
 * meio de uma entrada (que só guarda o pedido de autorização) passa intocada. O tempo do próprio
 * contêiner ({@code server.servlet.session.timeout}) é apenas uma rede de proteção da memória,
 * igual ao limite absoluto para o contêiner nunca descartar uma sessão antes de este filtro poder
 * vencê-la ({@link BrowserSessionLifetime#requireContainerTimeoutCovers}); este filtro torna os
 * dois limites exatos e testáveis com um relógio injetado.
 *
 * <p>Não é um bean do Spring, de propósito: um bean deste tipo também seria registrado pelo Spring
 * Boot como filtro de servlet para todas as rotas. Ele é construído e posto só na cadeia do
 * navegador.
 */
final class BrowserSessionLifetimeFilter extends OncePerRequestFilter {

  private final BrowserSessionLifetime lifetime;
  private final Clock clock;
  private final HandlerExceptionResolver exceptionResolver;
  private final String sessionCookieName;

  BrowserSessionLifetimeFilter(
      BrowserSessionLifetime lifetime,
      Clock clock,
      HandlerExceptionResolver exceptionResolver,
      String sessionCookieName) {
    this.lifetime = Objects.requireNonNull(lifetime, "lifetime");
    this.clock = Objects.requireNonNull(clock, "clock");
    this.exceptionResolver = Objects.requireNonNull(exceptionResolver, "exceptionResolver");
    this.sessionCookieName = Objects.requireNonNull(sessionCookieName, "sessionCookieName");
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    HttpSession session = request.getSession(false);
    BrowserSessionStart start = session == null ? null : BrowserSessionStart.of(session);
    if (start == null) {
      chain.doFilter(request, response);
      return;
    }
    Instant now = clock.instant();
    if (lifetime.isOver(start.signedInAt(), start.lastUsedAt(), now)) {
      expire(session, request, response);
      return;
    }
    BrowserSessionStart.recordUse(session, now);
    chain.doFilter(request, response);
  }

  private void expire(
      HttpSession session, HttpServletRequest request, HttpServletResponse response) {
    session.invalidate();
    SecurityContextHolder.clearContext();
    response.addHeader(
        HttpHeaders.SET_COOKIE,
        ResponseCookie.from(sessionCookieName, "")
            .path("/")
            .maxAge(0)
            .httpOnly(true)
            .secure(true)
            .sameSite("Lax")
            .build()
            .toString());
    if (exceptionResolver.resolveException(
            request, response, null, new BrowserSessionExpiredException())
        == null) {
      // Falha fechada: se nenhum tratador escreveu um corpo, a requisição continua recusada.
      response.setStatus(HttpStatus.UNAUTHORIZED.value());
    }
  }
}

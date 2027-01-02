package com.guilhermedosantoss.nexus.bootstrap.security;

import com.guilhermedosantoss.nexus.bootstrap.error.RequestRateLimitedException;
import com.guilhermedosantoss.nexus.bootstrap.security.RateLimitPolicy.Charge;
import com.guilhermedosantoss.nexus.bootstrap.security.RateLimitPolicy.Stage;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * Recusa uma requisição com {@code 429 request.rate_limited} e um cabeçalho {@code Retry-After}
 * quando um dos limites em que ela é contada se esgota (SEC-02, ADR-019).
 *
 * <p>Fica dentro de cada cadeia de segurança, depois de quem escreve os cabeçalhos, para a recusa
 * levar os mesmos cabeçalhos de segurança de qualquer outra resposta, e na posição de que a etapa
 * precisa: a anterior à autenticação vem antes da validação do token, e a posterior, quando já se
 * sabe quem chama (ver {@link HttpSecurityConfiguration}). A recusa é escrita pelo resolvedor de
 * exceções do MVC, como todo outro erro, então o formato dela é definido num lugar só.
 *
 * <p>Uma requisição recusada não segue adiante: nada chega ao banco, e nenhum código de negócio
 * roda. Os dispatches de ERROR do contêiner não são contados de novo ({@link OncePerRequestFilter}
 * os pula).
 */
final class RateLimitFilter extends OncePerRequestFilter {

  private final RateLimitPolicy policy;
  private final List<Stage> stages;
  private final HandlerExceptionResolver exceptionResolver;

  /**
   * Cria o filtro.
   *
   * @param policy decide em quais limites a requisição é contada
   * @param stages as etapas que esta instância avalia, em ordem
   * @param exceptionResolver escreve a recusa como o documento de erro da aplicação
   */
  RateLimitFilter(
      RateLimitPolicy policy, List<Stage> stages, HandlerExceptionResolver exceptionResolver) {
    this.policy = Objects.requireNonNull(policy, "policy");
    this.stages = List.copyOf(stages);
    this.exceptionResolver = Objects.requireNonNull(exceptionResolver, "exceptionResolver");
  }

  /**
   * Uma marca por conjunto de etapas. A cadeia de integração tem duas instâncias desta classe (uma
   * por etapa); com a marca padrão, que leva o nome da classe, a segunda veria a marca da primeira
   * e pularia a requisição sem contar nada.
   */
  @Override
  protected String getAlreadyFilteredAttributeName() {
    return RateLimitFilter.class.getName() + stages + ".FILTERED";
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    for (Stage stage : stages) {
      for (Charge charge : policy.charges(stage, request)) {
        Duration wait = charge.limiter().acquire(charge.key());
        if (!wait.isZero()) {
          policy.recordRefusal(charge.limiter());
          refuse(request, response, wait);
          return;
        }
      }
    }
    chain.doFilter(request, response);
  }

  private void refuse(HttpServletRequest request, HttpServletResponse response, Duration wait) {
    if (exceptionResolver.resolveException(
            request, response, null, new RequestRateLimitedException(wait))
        == null) {
      // Falha fechada: se nenhum tratador escreveu um corpo, a requisição continua recusada.
      response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
    }
  }
}

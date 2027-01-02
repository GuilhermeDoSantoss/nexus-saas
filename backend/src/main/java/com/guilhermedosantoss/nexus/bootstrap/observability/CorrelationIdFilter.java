package com.guilhermedosantoss.nexus.bootstrap.observability;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Dá a toda requisição um identificador de correlação, o expõe ao contexto de log e o devolve a
 * quem chama.
 *
 * <p>A ordem importa: o filtro roda antes da cadeia de segurança, então uma requisição recusada na
 * autenticação também é registrada e respondida com identificador. Movê-lo para depois da segurança
 * deixaria sem correlação justamente as requisições recusadas, as que mais se investigam.
 *
 * <p>O contexto de log pertence à thread, e as threads de requisição são reaproveitadas. Por isso o
 * identificador é retirado num bloco {@code finally}: sem ele, uma thread levaria o da requisição
 * anterior para o que registrasse em seguida.
 *
 * <p>O filtro também roda no dispatch de ERROR do contêiner (uma segunda passada sobre a mesma
 * requisição, depois de a primeira terminar e limpar o contexto). O identificador é recuperado de
 * um atributo da requisição, para a resposta de erro e o registro dela manterem o da original.
 * Dispatches assíncronos não são cobertos: a aplicação não os usa, e o código que entrega trabalho
 * a outra thread precisa passar o identificador explicitamente.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class CorrelationIdFilter extends OncePerRequestFilter {

  /** O dispatch de ERROR precisa ser filtrado: é onde os erros do contêiner são respondidos. */
  @Override
  protected boolean shouldNotFilterErrorDispatch() {
    return false;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    String correlationId = (String) request.getAttribute(CorrelationId.REQUEST_ATTRIBUTE);
    if (correlationId == null) {
      correlationId = CorrelationId.acceptOrGenerate(request.getHeader(CorrelationId.HEADER));
      request.setAttribute(CorrelationId.REQUEST_ATTRIBUTE, correlationId);
    }
    // É escrito antes de a cadeia rodar: uma resposta enviada cedo por um filtro posterior ainda o
    // leva.
    response.setHeader(CorrelationId.HEADER, correlationId);

    MDC.put(CorrelationId.MDC_KEY, correlationId);
    try {
      filterChain.doFilter(request, response);
    } finally {
      MDC.remove(CorrelationId.MDC_KEY);
    }
  }
}

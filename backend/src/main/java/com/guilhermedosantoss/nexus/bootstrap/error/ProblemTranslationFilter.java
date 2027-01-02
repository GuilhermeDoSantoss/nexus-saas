package com.guilhermedosantoss.nexus.bootstrap.error;

import com.guilhermedosantoss.nexus.bootstrap.web.ApiResponseHeaders;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * Traduz uma exceção lançada por um filtro de servlet no documento de erro da aplicação, enquanto a
 * requisição ainda está sendo processada.
 *
 * <p>Por que existe: o tratador de exceções do MVC só vê o que acontece dentro do dispatcher
 * servlet. Uma exceção lançada antes (pela cadeia de segurança, quando as chaves do provedor de
 * identidade não podem ser buscadas, ou por qualquer outro filtro) subiria até o contêiner de
 * servlets, que a registra com o logger e a pilha de chamadas dele, fora do contexto de log da
 * requisição, e só então despacha para a página de erro, onde ela seria registrada pela segunda
 * vez. Numa queda do provedor de identidade, são duas pilhas de chamadas por requisição, uma delas
 * sem identificador de correlação.
 *
 * <p>Este filtro pega a exceção antes e a entrega ao mesmo resolvedor que os controllers usam,
 * então a falha é classificada por um só conjunto de regras, respondida uma vez e registrada uma
 * vez, com o identificador de correlação.
 *
 * <p>A ordem faz parte do contrato:
 *
 * <ul>
 *   <li>ele roda depois de {@code CorrelationIdFilter}, então o contexto de log ainda tem o
 *       identificador quando o problema é registrado;
 *   <li>ele roda antes da cadeia de segurança e de todo outro filtro que pode falhar, então as
 *       exceções deles passam por aqui.
 * </ul>
 *
 * <p>O que é deixado de propósito para o contêiner e, portanto, para {@link
 * ContainerErrorController}:
 *
 * <ul>
 *   <li>{@code java.lang.Error}: nunca é capturado aqui;
 *   <li>{@code IOException}: numa cadeia de filtros, quase sempre quer dizer que o cliente foi
 *       embora, e não há a quem responder;
 *   <li>uma resposta já enviada: nada pode ser reescrito, então a exceção é lançada de novo, sem
 *       mudança;
 *   <li>uma exceção que o resolvedor não conseguiu responder (ele devolve {@code null}): é lançada
 *       de novo;
 *   <li>status postos por {@code sendError}, que não são exceções.
 * </ul>
 */
@Component
@Order(ProblemTranslationFilter.ORDER)
class ProblemTranslationFilter extends OncePerRequestFilter {

  /**
   * Duas posições depois do filtro do identificador de correlação. A posição entre os dois é do
   * filtro de observação HTTP do Spring Boot, que tem de ficar por fora deste: ele lê o status
   * final da resposta, e aqui uma exceção já virou esse status.
   */
  static final int ORDER = Ordered.HIGHEST_PRECEDENCE + 2;

  private final HandlerExceptionResolver exceptionResolver;

  /**
   * Cria o filtro.
   *
   * @param exceptionResolver o resolvedor composto do MVC. O qualificador é obrigatório: vários
   *     beans implementam a interface, e só este alcança o tratador global de exceções
   */
  ProblemTranslationFilter(
      @Qualifier("handlerExceptionResolver") HandlerExceptionResolver exceptionResolver) {
    this.exceptionResolver = exceptionResolver;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    try {
      filterChain.doFilter(request, response);
    } catch (RuntimeException | ServletException failure) {
      if (response.isCommitted() || !render(failure, request, response)) {
        throw failure;
      }
    }
  }

  /**
   * Pede ao resolvedor do MVC que escreva o documento de erro.
   *
   * @return {@code false} quando nenhum tratador aceitou a exceção, para quem chama a deixar seguir
   */
  private boolean render(
      Exception failure, HttpServletRequest request, HttpServletResponse response) {
    Throwable cause = failure;
    while (cause instanceof ServletException wrapper && wrapper.getCause() != null) {
      // O dispatcher servlet embrulha o que não conseguiu tratar; o que é classificado é a causa.
      cause = wrapper.getCause();
    }
    if (!(cause instanceof Exception exception)) {
      return false;
    }
    // Descarta o que estava no buffer antes da falha, para o documento de erro ser o corpo inteiro.
    // O resolvedor escreve então o status e o tipo do conteúdo.
    response.resetBuffer();
    // Os filtros entre este e as cadeias de segurança recusam antes de uma cadeia escrever qualquer
    // coisa. Uma exceção que atravessou uma cadeia encontra os cabeçalhos escritos: a cadeia faz
    // isso na saída.
    ApiResponseHeaders.addMissingTo(response);
    return exceptionResolver.resolveException(request, response, null, exception) != null;
  }
}

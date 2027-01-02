package com.guilhermedosantoss.nexus.bootstrap.error;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerMapping;

/**
 * Escreve o registro de log que corresponde a uma resposta de erro.
 *
 * <p>A resposta leva só o que é seguro publicar; o registro leva o resto (a exceção e, em erro do
 * servidor, a pilha de chamadas). Os dois têm o mesmo identificador de correlação, que já está no
 * contexto do log, então quem opera vai do identificador que o cliente informa até a causa.
 *
 * <p>O nível segue quem precisa agir: {@code ERROR} para erro do servidor (alguém tem de olhar),
 * {@code WARN} para operação negada (pode ser um ataque ou um papel mal configurado), {@code INFO}
 * para os demais erros de quem chama e {@code DEBUG} para requisições sem autenticação, que chegam
 * em massa de varredores e enterrariam os registros úteis.
 *
 * <p>O caminho da requisição nunca é registrado como veio: caminhos podem trazer segredos, como
 * tokens de convite. Quando um handler foi encontrado, registra-se o padrão da rota no lugar.
 *
 * <p>Todo problema também é contado ({@code nexus_http_problems_total}, OBS-02) por status e
 * código. Os dois são conjuntos fechados, fixados pelo código (o catálogo de erros), então a
 * cardinalidade do contador é limitada seja qual for o tráfego; rota, organização e identidade não
 * são rótulos. É daqui que o painel e os alertas de segurança leem: recusas de autenticação e de
 * autorização por motivo, recusas de quota, recusas por limite de frequência e erros do servidor,
 * tudo num lugar só.
 *
 * <p>Os contadores dos erros da própria plataforma existem desde a subida, em zero. Um contador que
 * nasce no primeiro incremento não dá ao Prometheus com o que comparar: {@code rate} e {@code
 * increase} leriam a primeira rajada depois de uma subida como ausência de mudança, e um ataque a
 * uma aplicação recém-iniciada não acenderia alerta (OBS-07). Os códigos de negócio são declarados
 * por cada módulo e nenhum alerta os lê, então continuam aparecendo na primeira ocorrência.
 */
@Component
class ProblemLogger {

  private static final Logger LOGGER = LoggerFactory.getLogger(ProblemLogger.class);
  private static final String FORMAT = "HTTP problem status={} code={} method={} route={}";
  private static final String UNMATCHED_ROUTE = "-";
  private static final String PROBLEMS_METER = "nexus.http.problems";

  private final MeterRegistry meters;

  ProblemLogger(MeterRegistry meters) {
    this.meters = Objects.requireNonNull(meters, "meters");
    for (PlatformError error : PlatformError.values()) {
      problems(error.type().status().value(), error.code().value());
    }
  }

  /**
   * Registra o problema.
   *
   * @param cause exceção que produziu o problema, ou {@code null} quando só o status é conhecido; a
   *     pilha de chamadas só é escrita em erro do servidor
   */
  void record(ProblemDetail problem, HttpServletRequest request, Throwable cause) {
    int status = problem.getStatus();
    Object code = problem.getProperties() == null ? null : problem.getProperties().get("code");
    String method = OriginalRequest.methodOf(request);
    String route = routeOf(request);
    problems(status, String.valueOf(code)).increment();

    if (status >= 500) {
      LOGGER.error(FORMAT, status, code, method, route, cause);
    } else if (status == 403) {
      LOGGER.warn(FORMAT, status, code, method, route);
    } else if (status == 401) {
      LOGGER.debug(FORMAT, status, code, method, route);
    } else {
      LOGGER.info(FORMAT, status, code, method, route);
    }
  }

  // A única definição do nome e dos rótulos do contador: o registro e o incremento precisam
  // concordar, ou o zero registrado na subida pertenceria a outra série.
  private Counter problems(int status, String code) {
    return meters.counter(PROBLEMS_METER, "status", Integer.toString(status), "code", code);
  }

  private static String routeOf(HttpServletRequest request) {
    // No dispatch de ERROR, o padrão encontrado é o da própria página de erro, que não diz nada.
    if (request.getDispatcherType() != DispatcherType.REQUEST) {
      return UNMATCHED_ROUTE;
    }
    Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
    return pattern == null ? UNMATCHED_ROUTE : pattern.toString();
  }
}

package com.guilhermedosantoss.nexus.bootstrap.error;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.guilhermedosantoss.nexus.bootstrap.security.IntegrationRoute;
import com.guilhermedosantoss.nexus.bootstrap.security.IntegrationRouteCatalog;
import com.guilhermedosantoss.nexus.bootstrap.security.IntegrationScope;
import com.guilhermedosantoss.nexus.bootstrap.web.PageResponseHeaders;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;
import com.guilhermedosantoss.nexus.testsupport.HttpProbe;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.ProblemDocument;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.core.MethodParameter;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Prova o contrato de erro por HTTP real, para falhas de toda origem: transporte HTTP, validação,
 * autenticação, autorização, aplicação e domínio, infraestrutura, e erros levantados antes de
 * qualquer controller rodar.
 *
 * <p>Para não depender de nenhum endpoint de negócio, as falhas são provocadas por um controller e
 * um filtro de sondagem que só existem no contexto deste teste. São classes aninhadas de propósito:
 * o Spring Boot exclui da varredura de componentes as classes aninhadas num teste, então elas são
 * registradas aqui por {@code @Import} e nunca vazam para outra suíte. A API de integração nega
 * toda operação que ninguém declarou ({@code IAM-03}), então {@link ProbeRoutes} declara os
 * caminhos de sondagem, para todo método, atrás de {@link #PROBE_SCOPE}: as requisições chegam ao
 * controller, e o que se testa é o contrato de erro, e não as regras de scope.
 *
 * <p>Toda resposta é lida por {@link ProblemDocument}, que confere a estrutura do contrato e a
 * ausência de informação interna; cada teste acrescenta depois o que é próprio dele.
 */
@IntegrationTest
@Import({
  ProblemDetailsIntegrationTest.ProbeController.class,
  ProblemDetailsIntegrationTest.FailingFilter.class,
  ProblemDetailsIntegrationTest.ProbeRoutes.class
})
class ProblemDetailsIntegrationTest {

  private static final String PROBES = "/api/v1/problem-probes";

  /** A capacidade que os tokens de sondagem levam; qualquer scope declarado serviria. */
  private static final String PROBE_SCOPE = IntegrationScope.TASKS_READ.value();

  /** Plantado em mensagens de exceção para provar que nenhuma delas chega a uma resposta. */
  private static final String INTERNAL_MARKER = "INTERNAL-MARKER-7f3a91";

  private final HttpProbe http;
  private final TestIdentityProvider identityProvider = TestIdentityProvider.shared();
  private final ListAppender<ILoggingEvent> problemLog = new ListAppender<>();

  /**
   * O que o contêiner de servlets registra sozinho. Ele só escreve ali quando uma falha escapou da
   * aplicação, com a própria pilha de chamadas e fora do contexto de log da requisição.
   */
  private final ListAppender<ILoggingEvent> containerLog = new ListAppender<>();

  ProblemDetailsIntegrationTest(@Value("${local.server.port}") int port) {
    this.http = new HttpProbe(port);
  }

  @BeforeEach
  void captureLogs() {
    problemLog.start();
    problemLogger().addAppender(problemLog);
    containerLog.start();
    containerLogger().addAppender(containerLog);
  }

  @AfterEach
  void releaseLogs() {
    problemLogger().detachAppender(problemLog);
    problemLog.stop();
    containerLogger().detachAppender(containerLog);
    containerLog.stop();
  }

  // --------------------------------------------------------------------------- aplicação e domínio

  /**
   * Uma linha por categoria de negócio: o módulo escolhe o código e o detalhe, e a borda escolhe o
   * status e o tipo de problema. O detalhe é publicado como escrito porque o contrato da exceção
   * diz que ele é seguro.
   */
  @ParameterizedTest
  @CsvSource({
    "INVALID_INPUT,          400, /problems/bad-request,             Bad request",
    "ACCESS_DENIED,          403, /problems/access-denied,           Access denied",
    "NOT_FOUND,              404, /problems/not-found,               Resource not found",
    "CONFLICT,               409, /problems/conflict,                Conflict",
    "PRECONDITION_FAILED,    412, /problems/precondition-failed,     Precondition failed",
    "RULE_VIOLATION,         422, /problems/business-rule-violation, Business rule violation",
    "DEPENDENCY_UNAVAILABLE, 503, /problems/service-unavailable,     Service unavailable"
  })
  void businessFailureIsTranslatedByCategory(
      ErrorCategory category, int status, String type, String title) {
    HttpResponse<String> response = authenticatedGet(PROBES + "/business/" + category);

    assertThat(response.statusCode()).isEqualTo(status);
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.type()).isEqualTo(type);
    assertThat(problem.title()).isEqualTo(title);
    assertThat(problem.code()).isEqualTo("probes." + category.name().toLowerCase(Locale.ROOT));
    assertThat(problem.detail()).isEqualTo("Probe failure of category " + category + ".");
    assertThat(problem.instance()).isEqualTo(PROBES + "/business/" + category);
  }

  // ------------------------------------------------------------------- inesperado e infraestrutura

  /**
   * Um defeito não pode dizer nada a quem chama além de como relatá-lo. A mensagem plantada tem o
   * que uma de verdade poderia ter (SQL, um número de cartão, um marcador); nada dela pode aparecer
   * na resposta, enquanto a entrada do log mantém a exceção e tem o mesmo identificador de
   * correlação da resposta.
   */
  @Test
  void unexpectedFailureHidesItsCauseFromTheCallerAndKeepsItInTheLog() {
    HttpResponse<String> response = authenticatedGet(PROBES + "/unexpected");

    assertThat(response.statusCode()).isEqualTo(500);
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.code()).isEqualTo("platform.internal_error");
    assertThat(problem.type()).isEqualTo("/problems/internal-error");
    assertThat(problem.rawBody()).doesNotContain(INTERNAL_MARKER, "4111", "payments");

    ILoggingEvent entry = singleLogEntry();
    assertThat(entry.getLevel()).isEqualTo(Level.ERROR);
    assertThat(entry.getFormattedMessage())
        .isEqualTo(
            "HTTP problem status=500 code=platform.internal_error method=GET route="
                + PROBES
                + "/unexpected");
    assertThat(entry.getThrowableProxy().getMessage()).contains(INTERNAL_MARKER);
    assertThat(entry.getMDCPropertyMap()).containsEntry("correlationId", problem.correlationId());
  }

  /**
   * Um comando cancelado pelo teto do pool de runtime (R-17), de ponta a ponta: o PostgreSQL real o
   * cancela, o driver e o Spring o classificam como passageiro, e se diz a quem chama para repetir,
   * sem revelar o comando nem o motivo.
   */
  @Test
  void aStatementCancelledByTheCeilingIsReportedAsRetryableWithoutItsDetails() {
    HttpResponse<String> response = authenticatedGet(PROBES + "/statement-timeout");

    assertThat(response.statusCode()).isEqualTo(503);
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.code()).isEqualTo("platform.dependency_unavailable");
    assertThat(problem.rawBody()).doesNotContain("pg_sleep", "statement timeout", "canceling");
    assertThat(singleLogEntry().getLevel()).isEqualTo(Level.ERROR);
  }

  /**
   * Um banco fora do alcance é, para quem chama, algo a repetir, e os detalhes dele não são para
   * publicar.
   */
  @Test
  void unreachableDependencyIsReportedAsRetryableWithoutItsDetails() {
    HttpResponse<String> response = authenticatedGet(PROBES + "/database-unavailable");

    assertThat(response.statusCode()).isEqualTo(503);
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.code()).isEqualTo("platform.dependency_unavailable");
    assertThat(problem.rawBody()).doesNotContain(INTERNAL_MARKER, "db.internal", "5432");
    assertThat(singleLogEntry().getLevel()).isEqualTo(Level.ERROR);
  }

  /**
   * Uma falha de acesso a dados que não é um problema de conexão é um defeito do código. Relatá-la
   * como 503 convidaria os clientes a repetir algo que nunca pode dar certo.
   */
  @Test
  void dataAccessDefectIsNotDisguisedAsUnavailability() {
    HttpResponse<String> response = authenticatedGet(PROBES + "/data-access-defect");

    assertThat(response.statusCode()).isEqualTo(500);
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.code()).isEqualTo("platform.internal_error");
    assertThat(problem.rawBody()).doesNotContain(INTERNAL_MARKER, "constraint", "tenant");
  }

  // ------------------------------------------------------------------------ transporte e validação

  @Test
  void unreadableBodyIsABadRequest() {
    HttpResponse<String> response =
        http.exchange(
            "POST",
            PROBES + "/echo",
            Map.of("Authorization", bearer(), "Content-Type", "application/json"),
            "{\"name\": \"" + INTERNAL_MARKER);

    assertThat(response.statusCode()).isEqualTo(400);
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.code()).isEqualTo("request.malformed_body");
    // A mensagem do analisador cita a entrada ofensiva; a resposta não pode.
    assertThat(problem.rawBody()).doesNotContain(INTERNAL_MARKER);
  }

  /**
   * Um corpo que repete um campo é recusado, em vez de lido com o último valor: um proxy ou uma
   * biblioteca cliente que fica com o primeiro agiria, senão, sobre um documento diferente do da
   * aplicação (SEC-03).
   */
  @Test
  void aBodyThatRepeatsAMemberIsABadRequest() {
    HttpResponse<String> response =
        http.exchange(
            "POST",
            PROBES + "/echo",
            Map.of("Authorization", bearer(), "Content-Type", "application/json"),
            "{\"name\": \"first\", \"name\": \"" + INTERNAL_MARKER + "\"}");

    assertThat(response.statusCode()).isEqualTo(400);
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.code()).isEqualTo("request.malformed_body");
    assertThat(problem.rawBody()).doesNotContain(INTERNAL_MARKER);
  }

  @Test
  void parameterOfTheWrongTypeNamesTheParameterButNotItsValue() {
    HttpResponse<String> response = authenticatedGet(PROBES + "/typed?limit=" + INTERNAL_MARKER);

    assertThat(response.statusCode()).isEqualTo(400);
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.code()).isEqualTo("request.invalid_parameter");
    assertThat(problem.details())
        .containsExactly(
            Map.of("field", "limit", "code", "typeMismatch", "message", "has an invalid format"));
    assertThat(problem.rawBody()).doesNotContain(INTERNAL_MARKER);
    // O valor hostil estava na query string, que não faz parte de instance.
    assertThat(problem.instance()).isEqualTo(PROBES + "/typed");
  }

  /**
   * Uma query string com codificação percentual inválida só é recusada pelo contêiner quando um
   * parâmetro é lido pela primeira vez, dentro da aplicação, com uma exceção que o framework não
   * traduz. É um engano de quem chama: responder 500 deixaria qualquer um aumentar à vontade a taxa
   * de erros do servidor e os alertas que a acompanham.
   *
   * <p>Um socket direto é usado porque um cliente HTTP se recusa a enviar um alvo assim.
   */
  @Test
  void undecodableQueryStringIsABadRequestAndNotAServerError() {
    String response =
        http.sendRaw(
            "GET "
                + PROBES
                + "/typed?limit=%zz HTTP/1.1\r\nHost: localhost\r\nAuthorization: "
                + bearer()
                + "\r\nConnection: close\r\n\r\n");

    assertThat(response).startsWith("HTTP/1.1 400");
    assertThat(response)
        .contains("Content-Type: application/problem+json")
        .contains("\"code\":\"request.invalid_parameter\"")
        .contains("\"instance\":\"" + PROBES + "/typed\"")
        .doesNotContain("%zz", "decoding", "Exception");
    assertThat(singleLogEntry().getLevel()).isEqualTo(Level.INFO);
  }

  @Test
  void missingParameterAndMissingHeaderAreNamed() {
    ProblemDocument missingParameter = ProblemDocument.of(authenticatedGet(PROBES + "/typed"));
    ProblemDocument missingHeader = ProblemDocument.of(authenticatedGet(PROBES + "/with-header"));

    assertThat(missingParameter.code()).isEqualTo("request.invalid_parameter");
    assertThat(missingParameter.details())
        .containsExactly(Map.of("field", "limit", "code", "required", "message", "is required"));
    assertThat(missingHeader.details())
        .containsExactly(Map.of("field", "If-Match", "code", "required", "message", "is required"));
  }

  /**
   * A extensão {@code details} de ponta a ponta. O valor recusado é plantado no resultado da
   * conversão e não pode ser serializado.
   */
  @Test
  void validationFailureListsEachViolationWithoutTheRejectedValue() {
    HttpResponse<String> response = authenticatedGet(PROBES + "/validation");

    assertThat(response.statusCode()).isEqualTo(400);
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.type()).isEqualTo("/problems/validation-failed");
    assertThat(problem.code()).isEqualTo("request.validation_failed");
    assertThat(problem.details())
        .containsExactly(
            Map.of("field", "name", "code", "Size", "message", "size must be 3 to 80"));
    assertThat(problem.rawBody()).doesNotContain(INTERNAL_MARKER);
  }

  @Test
  void unsupportedMethodKeepsTheAllowHeader() {
    HttpResponse<String> response =
        http.exchange("DELETE", PROBES + "/ok", Map.of("Authorization", bearer()), null);

    assertThat(response.statusCode()).isEqualTo(405);
    assertThat(ProblemDocument.of(response).code()).isEqualTo("request.method_not_allowed");
    assertThat(response.headers().firstValue("Allow"))
        .hasValueSatisfying(allow -> assertThat(allow).contains("GET"));
  }

  @Test
  void unsupportedContentTypeIsReported() {
    HttpResponse<String> response =
        http.exchange(
            "POST",
            PROBES + "/echo",
            Map.of("Authorization", bearer(), "Content-Type", "text/plain"),
            "plain text");

    assertThat(response.statusCode()).isEqualTo(415);
    assertThat(ProblemDocument.of(response).code()).isEqualTo("request.unsupported_media_type");
  }

  /**
   * Quem chama pediu uma representação que o endpoint não produz. O próprio erro continua sendo
   * entregue como um Problem Details: um erro que o cliente não consegue ler não ajuda ninguém.
   */
  @Test
  void notAcceptableIsStillAnsweredAsAProblemDocument() {
    HttpResponse<String> response =
        http.exchange(
            "GET",
            PROBES + "/ok",
            Map.of("Authorization", bearer(), "Accept", "application/xml"),
            null);

    assertThat(response.statusCode()).isEqualTo(406);
    assertThat(ProblemDocument.of(response).code()).isEqualTo("request.not_acceptable");
  }

  @Test
  void unknownRouteIsNotFound() {
    // Dentro de um padrão declarado, então a autorização a deixa passar, e quem responde é a falta
    // de um método que a atenda.
    HttpResponse<String> response = authenticatedGet(PROBES + "/route-that-does-not-exist");

    assertThat(response.statusCode()).isEqualTo(404);
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.code()).isEqualTo("request.route_not_found");
    assertThat(problem.type()).isEqualTo("/problems/not-found");
  }

  /**
   * Um erro do cliente que o catálogo não lista mantém o status e continua um documento completo:
   * {@code ProblemDocument} exige todos os campos, inclusive {@code type} e {@code title}, que o
   * framework deixaria fora do JSON se a aplicação não os definisse.
   */
  @Test
  void clientErrorOutsideTheCatalogueIsACompleteDocumentOfTheDefaultType() {
    HttpResponse<String> response = authenticatedGet(PROBES + "/uncatalogued-status");

    assertThat(response.statusCode()).isEqualTo(429);
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.type()).isEqualTo("about:blank");
    assertThat(problem.title()).isEqualTo("Too Many Requests");
    assertThat(problem.code()).isEqualTo("request.rejected");
    assertThat(problem.rawBody()).doesNotContain(INTERNAL_MARKER);
  }

  // -------------------------------------------------------------------- autenticação e autorização

  /**
   * As recusas feitas pela cadeia de filtros de segurança, antes do Spring MVC, usam o mesmo
   * documento. As três superfícies são cobertas porque cada uma tem a própria cadeia de filtros e o
   * próprio ponto de entrada. {@code /console} representa a última cadeia: nenhuma outra o atende.
   * O caminho raiz fazia esse papel e não pode mais, porque agora é a página pública de entrada da
   * interface.
   */
  @ParameterizedTest
  @CsvSource({"/console", "/actuator/env", "/api/v1/problem-probes/ok"})
  void anonymousRequestIsAskedToAuthenticateOnEverySurface(String path) {
    HttpResponse<String> response = http.get(path);

    assertThat(response.statusCode()).isEqualTo(401);
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.code()).isEqualTo("auth.authentication_required");
    assertThat(problem.type()).isEqualTo("/problems/unauthenticated");
    assertThat(problem.instance()).isEqualTo(path);
  }

  /**
   * O cabeçalho e o corpo são produzidos por componentes diferentes e têm de contar a mesma
   * história: uma requisição sem credencial recebe o esquema sem mais nada (RFC 6750, seção 3) e
   * {@code auth.authentication_required}.
   */
  @Test
  void anonymousRequestToTheIntegrationApiIsChallengedWithTheBareScheme() {
    HttpResponse<String> response = http.get(PROBES + "/ok");

    assertThat(ProblemDocument.of(response).code()).isEqualTo("auth.authentication_required");
    assertThat(response.headers().allValues("WWW-Authenticate")).containsExactly("Bearer");
  }

  /**
   * Seja o que for que há de errado num token, a resposta diz a mesma coisa, no corpo e no
   * cabeçalho de desafio. Dizer a um atacante qual conferência falhou (assinatura, emissor,
   * audiência, validade) guiaria a próxima tentativa; o cabeçalho é conferido literalmente porque é
   * onde o desafio padrão do framework levava a mensagem do decodificador e uma URL montada com o
   * cabeçalho {@code Host}.
   */
  @Test
  void rejectedTokensAreIndistinguishableInTheBodyAndInTheChallenge() {
    List<String> rejectedTokens =
        List.of(
            identityProvider.expiredToken(),
            identityProvider.tokenForAudience("another-api"),
            identityProvider.tokenFromIssuer("https://attacker.test.invalid/realms/nexus"),
            identityProvider.tokenSignedByUntrustedKey(),
            "not-a-jwt");

    for (String token : rejectedTokens) {
      HttpResponse<String> response = http.getWithBearerToken(PROBES + "/ok", token);

      assertThat(response.statusCode()).isEqualTo(401);
      ProblemDocument problem = ProblemDocument.of(response);
      assertThat(problem.code()).isEqualTo("auth.invalid_token");
      assertThat(problem.detail())
          .isEqualTo("The access token is malformed, expired or not valid for this API.");
      assertThat(response.headers().allValues("WWW-Authenticate"))
          .containsExactly("Bearer error=\"invalid_token\"");
    }
  }

  @Test
  void deniedOperationIsForbiddenAndLoggedAsAWarning() {
    HttpResponse<String> response = authenticatedGet(PROBES + "/access-denied");

    assertThat(response.statusCode()).isEqualTo(403);
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.code()).isEqualTo("auth.access_denied");
    assertThat(problem.rawBody()).doesNotContain(INTERNAL_MARKER);
    assertThat(singleLogEntry().getLevel()).isEqualTo(Level.WARN);
  }

  // ------------------------------------------------------------------------- antes dos controllers

  /**
   * O firewall HTTP recusa um caminho com ponto e vírgula antes de uma cadeia de filtros ser
   * escolhida e o relata com {@code sendError}. O contêiner então monta o erro num segundo
   * despacho; esse caminho tem de produzir o mesmo contrato e manter o identificador de correlação
   * da requisição. O parâmetro de caminho é o que foi recusado, então não é repetido em {@code
   * instance}.
   */
  @Test
  void requestRefusedByTheFirewallIsRenderedThroughTheErrorDispatch() {
    HttpResponse<String> response =
        http.exchange(
            "GET",
            PROBES + "/ok;jsessionid=" + INTERNAL_MARKER,
            Map.of("Authorization", bearer(), "X-Correlation-Id", "firewall-probe-0001"),
            null);

    assertThat(response.statusCode()).isEqualTo(400);
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.code()).isEqualTo("request.rejected");
    assertThat(problem.type()).isEqualTo("/problems/bad-request");
    assertThat(problem.correlationId()).isEqualTo("firewall-probe-0001");
    assertThat(problem.instance()).isEqualTo(PROBES + "/ok");
    assertThat(problem.rawBody()).doesNotContain(INTERNAL_MARKER);
  }

  /**
   * Uma exceção lançada por um filtro de servlet nunca chega sozinha ao tratador de exceções do
   * MVC. Ela tem de ser classificada pelas mesmas regras, não pode expor a mensagem dela e tem de
   * ser registrada exatamente uma vez, dentro do contexto de log da requisição. O log do contêiner
   * continuar vazio é o que mostra que a falha foi traduzida antes de sair da aplicação.
   */
  @Test
  void failureInsideAFilterIsTranslatedOnceWithTheCorrelationId() {
    HttpResponse<String> response =
        http.exchange(
            "GET",
            PROBES + "/ok",
            Map.of("Authorization", bearer(), FailingFilter.TRIGGER, "unexpected"),
            null);

    assertThat(response.statusCode()).isEqualTo(500);
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.code()).isEqualTo("platform.internal_error");
    assertThat(problem.instance()).isEqualTo(PROBES + "/ok");
    assertThat(problem.rawBody()).doesNotContain(INTERNAL_MARKER);

    ILoggingEvent entry = singleLogEntry();
    assertThat(entry.getLevel()).isEqualTo(Level.ERROR);
    assertThat(entry.getThrowableProxy().getMessage()).contains(INTERNAL_MARKER);
    assertThat(entry.getMDCPropertyMap()).containsEntry("correlationId", problem.correlationId());
    assertThat(containerFailures()).isEmpty();
  }

  /**
   * Uma falha de negócio levantada num filtro mantém o próprio código e status nesse mesmo caminho.
   */
  @Test
  void businessFailureInsideAFilterKeepsItsCode() {
    HttpResponse<String> response =
        http.exchange(
            "GET",
            PROBES + "/ok",
            Map.of("Authorization", bearer(), FailingFilter.TRIGGER, "business"),
            null);

    assertThat(response.statusCode()).isEqualTo(409);
    assertThat(ProblemDocument.of(response).code()).isEqualTo("probes.conflict");
    assertThat(containerFailures()).isEmpty();
  }

  /**
   * Um {@code java.lang.Error} não é traduzido dentro da aplicação, de propósito: chega ao
   * contêiner, que o registra e monta a página de erro. Quem chama continua recebendo o contrato. É
   * também o caso de controle dos dois testes acima: mostra que o log do contêiner de fato recebe
   * uma entrada quando uma falha escapa, então um log vazio ali quer dizer alguma coisa.
   */
  @Test
  void errorInsideAFilterReachesTheContainerAndIsStillAnsweredWithTheContract() {
    HttpResponse<String> response =
        http.exchange(
            "GET",
            PROBES + "/ok",
            Map.of("Authorization", bearer(), FailingFilter.TRIGGER, "error"),
            null);

    assertThat(response.statusCode()).isEqualTo(500);
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.code()).isEqualTo("platform.internal_error");
    assertThat(problem.rawBody()).doesNotContain(INTERNAL_MARKER);
    assertThat(containerFailures()).isNotEmpty();
  }

  /**
   * A mesma falha para uma pessoa que abriu uma página. A cadeia já escreveu os próprios cabeçalhos
   * quando o contêiner monta o erro, então é aqui que duas políticas de segurança de conteúdo
   * poderiam acabar numa resposta só; o navegador imporia as duas, e a página perderia os estilos.
   */
  @Test
  void anErrorThatReachesTheContainerIsAnsweredToAPersonWithOnePolicy() {
    HttpResponse<String> response =
        http.exchange(
            "GET", "/home", Map.of("Accept", "text/html", FailingFilter.TRIGGER, "error"), null);

    assertThat(response.statusCode()).isEqualTo(500);
    assertThat(response.body())
        .contains("Unavailable error fixture")
        .doesNotContain(INTERNAL_MARKER);
    assertThat(response.headers().allValues("Content-Security-Policy"))
        .containsExactly(PageResponseHeaders.CONTENT_SECURITY_POLICY);
    assertThat(response.headers().allValues("X-Frame-Options")).containsExactly("DENY");
  }

  // ------------------------------------------------------------------- identificador de correlação

  @Test
  void wellFormedInboundCorrelationIdIsEchoedInHeaderBodyAndLog() {
    HttpResponse<String> response =
        http.exchange(
            "GET",
            PROBES + "/business/CONFLICT",
            Map.of("Authorization", bearer(), "X-Correlation-Id", "client-trace-20261220-0001"),
            null);

    assertThat(ProblemDocument.of(response).correlationId())
        .isEqualTo("client-trace-20261220-0001");
    ILoggingEvent entry = singleLogEntry();
    assertThat(entry.getLevel()).isEqualTo(Level.INFO);
    assertThat(entry.getMDCPropertyMap())
        .containsEntry("correlationId", "client-trace-20261220-0001");
  }

  /** O valor hostil não pode aparecer no cabeçalho, no corpo nem no contexto de log. */
  @Test
  void hostileInboundCorrelationIdIsReplaced() {
    String hostile = "<script>alert('" + INTERNAL_MARKER + "')</script>";

    HttpResponse<String> response =
        http.exchange(
            "GET",
            PROBES + "/business/CONFLICT",
            Map.of("Authorization", bearer(), "X-Correlation-Id", hostile),
            null);

    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.correlationId())
        .matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
    assertThat(problem.rawBody()).doesNotContain(INTERNAL_MARKER);
    assertThat(singleLogEntry().getMDCPropertyMap().get("correlationId"))
        .isEqualTo(problem.correlationId());
  }

  /**
   * Duas requisições atendidas uma depois da outra, a segunda sem o cabeçalho. A segunda tem de
   * receber um identificador próprio, na resposta e na entrada do log dela, nunca o que a primeira
   * enviou. Que o contexto de log é mesmo esvaziado depois de cada requisição está provado em nível
   * de unidade por {@code CorrelationIdFilterTest}; um teste HTTP não tem como observar uma thread
   * de trabalho entre requisições.
   */
  @Test
  void correlationIdDoesNotLeakIntoTheNextRequest() {
    ProblemDocument first =
        ProblemDocument.of(
            http.exchange(
                "GET",
                PROBES + "/business/CONFLICT",
                Map.of("Authorization", bearer(), "X-Correlation-Id", "first-request-0001"),
                null));
    ProblemDocument second = ProblemDocument.of(authenticatedGet(PROBES + "/business/CONFLICT"));

    assertThat(first.correlationId()).isEqualTo("first-request-0001");
    assertThat(second.correlationId()).isNotEqualTo("first-request-0001");
    assertThat(problemLog.list)
        .extracting(event -> event.getMDCPropertyMap().get("correlationId"))
        .containsExactly("first-request-0001", second.correlationId());
  }

  @Test
  void successfulResponsesCarryACorrelationIdToo() {
    HttpResponse<String> response = authenticatedGet(PROBES + "/ok");

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.headers().firstValue("X-Correlation-Id")).isPresent();
    assertThat(problemLog.list).isEmpty();
  }

  // --------------------------------------------------------------------------------------- suporte

  private HttpResponse<String> authenticatedGet(String path) {
    return http.getWithBearerToken(path, identityProvider.tokenWithScope(PROBE_SCOPE));
  }

  private String bearer() {
    return "Bearer " + identityProvider.tokenWithScope(PROBE_SCOPE);
  }

  private ILoggingEvent singleLogEntry() {
    assertThat(problemLog.list).as("log entries of the problem").hasSize(1);
    return problemLog.list.get(0);
  }

  private static Logger problemLogger() {
    return (Logger) LoggerFactory.getLogger(ProblemLogger.class);
  }

  /**
   * As falhas que o contêiner de servlets registrou sozinho. Entradas informativas (o início do
   * servlet de despacho na primeira requisição) não são falhas e ficam de fora.
   */
  private List<ILoggingEvent> containerFailures() {
    return containerLog.list.stream()
        .filter(event -> event.getLevel().isGreaterOrEqual(Level.WARN))
        .toList();
  }

  /**
   * O pai de todo logger que o contêiner de servlets embutido usa no processamento de requisições.
   */
  private static Logger containerLogger() {
    return (Logger) LoggerFactory.getLogger("org.apache.catalina");
  }

  /** Uma falha de negócio cujo código e detalhe saem da categoria em teste. */
  static final class ProbeFailure extends NexusException {
    private static final long serialVersionUID = 1L;

    ProbeFailure(ErrorCategory category) {
      super(
          ErrorCode.of("probes." + category.name().toLowerCase(Locale.ROOT)),
          category,
          "Probe failure of category " + category + ".");
    }
  }

  /**
   * Abre todo método nos caminhos de sondagem, para as requisições chegarem ao MVC e ao filtro de
   * sondagem.
   */
  @TestConfiguration(proxyBeanMethods = false)
  static class ProbeRoutes {

    @Bean
    @Primary
    IntegrationRouteCatalog probeCatalog() {
      return new IntegrationRouteCatalog(
          Stream.of(
                  HttpMethod.GET,
                  HttpMethod.POST,
                  HttpMethod.PUT,
                  HttpMethod.PATCH,
                  HttpMethod.DELETE)
              .map(method ->
                  new IntegrationRoute(method, PROBES + "/**", IntegrationScope.TASKS_READ))
              .toList());
    }
  }

  /** O corpo de requisição da sondagem; só a presença e o tipo de mídia dele importam. */
  record ProbeRequest(String name) {}

  /** Endpoints que falham, cada um, de um jeito específico. Só existem no contexto deste teste. */
  @RestController
  @RequestMapping(PROBES)
  static class ProbeController {

    private final JdbcClient jdbc;

    ProbeController(JdbcClient jdbc) {
      this.jdbc = jdbc;
    }

    /**
     * Um comando descontrolado de verdade no pool de runtime, cortado pelo teto de duração dele
     * (R-17).
     */
    @GetMapping("/statement-timeout")
    void statementTimeout() {
      jdbc.sql("select pg_sleep(8.5)").query(Object.class).single();
    }

    @GetMapping(value = "/ok", produces = "application/json")
    Map<String, String> ok() {
      return Map.of("status", "ok");
    }

    @GetMapping("/business/{category}")
    void business(@PathVariable ErrorCategory category) {
      throw new ProbeFailure(category);
    }

    @GetMapping("/unexpected")
    void unexpected() {
      throw new IllegalStateException(
          INTERNAL_MARKER + " select * from payments where card = '4111111111111111'");
    }

    @GetMapping("/database-unavailable")
    void databaseUnavailable() {
      throw new DataAccessResourceFailureException(
          INTERNAL_MARKER + " connection to db.internal:5432 refused");
    }

    @GetMapping("/data-access-defect")
    void dataAccessDefect() {
      throw new DataIntegrityViolationException(
          INTERNAL_MARKER + " violates constraint projects_tenant_fk of tenant 42");
    }

    @GetMapping("/access-denied")
    void accessDenied() {
      throw new AccessDeniedException(INTERNAL_MARKER + " role VIEWER may not archive projects");
    }

    @PostMapping(value = "/echo", consumes = "application/json")
    ProbeRequest echo(@RequestBody ProbeRequest request) {
      return request;
    }

    @GetMapping("/uncatalogued-status")
    void uncataloguedStatus() {
      throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, INTERNAL_MARKER);
    }

    @GetMapping("/typed")
    Map<String, Integer> typed(@RequestParam int limit) {
      return Map.of("limit", limit);
    }

    @GetMapping("/with-header")
    Map<String, String> withHeader(@RequestHeader("If-Match") String version) {
      return Map.of("version", version);
    }

    @GetMapping("/validation")
    void validation() throws Exception {
      Map<String, Object> target = new LinkedHashMap<>();
      target.put("name", INTERNAL_MARKER);
      BeanPropertyBindingResult binding =
          new BeanPropertyBindingResult(new ProbeRequest(INTERNAL_MARKER), "probeRequest");
      binding.rejectValue("name", "Size", "size must be 3 to 80");
      MethodParameter parameter =
          new MethodParameter(
              ProbeController.class.getDeclaredMethod("echo", ProbeRequest.class), 0);
      throw new MethodArgumentNotValidException(parameter, binding);
    }
  }

  /**
   * Falha dentro da cadeia de filtros do servlet, depois da autenticação, quando o cabeçalho que a
   * provoca está presente; deixa passar toda outra requisição.
   */
  static class FailingFilter implements Filter {

    static final String TRIGGER = "X-Probe-Filter-Failure";

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
        throws IOException, ServletException {
      String mode = ((HttpServletRequest) request).getHeader(TRIGGER);
      if ("unexpected".equals(mode)) {
        throw new IllegalStateException(INTERNAL_MARKER + " failure inside a filter");
      }
      if ("business".equals(mode)) {
        throw new ProbeFailure(ErrorCategory.CONFLICT);
      }
      if ("error".equals(mode)) {
        throw new LinkageError(INTERNAL_MARKER + " error inside a filter");
      }
      chain.doFilter(request, response);
    }
  }
}

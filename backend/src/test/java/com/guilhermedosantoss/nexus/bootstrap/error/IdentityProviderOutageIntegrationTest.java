package com.guilhermedosantoss.nexus.bootstrap.error;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.guilhermedosantoss.nexus.testsupport.HttpProbe;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.ProblemDocument;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.test.context.TestPropertySource;

/**
 * O comportamento da API de integração enquanto as chaves de assinatura do provedor de identidade
 * não podem ser buscadas.
 *
 * <p>A aplicação é iniciada com um endereço de chaves em que nada atende, que é como uma
 * indisponibilidade do Keycloak é vista daqui. Nesse estado um token não pode ser conferido, o que
 * não é o mesmo que um token ruim: responder 401 faria todo cliente bem configurado descartar uma
 * credencial válida. A indisponibilidade tem de aparecer como um 503 que pode ser repetido, sem
 * detalhe nenhum sobre o provedor.
 *
 * <p>A falha é levantada dentro da cadeia de filtros de segurança, antes de qualquer controller.
 * Durante uma indisponibilidade ela acontece em toda requisição autenticada, então o jeito de
 * registrá-la importa tanto quanto o de respondê-la: uma vez, pela aplicação, com o identificador
 * de correlação, e nunca pelo contêiner de servlets, cuja entrada levaria uma segunda pilha de
 * chamadas e nenhuma correlação.
 *
 * <p>As sondas de saúde não dependem do provedor de identidade, então a instância continua
 * recebendo tráfego e se recupera sozinha quando as chaves voltam ao alcance.
 */
@IntegrationTest
@TestPropertySource(
    properties =
        "spring.security.oauth2.resourceserver.jwt.jwk-set-uri="
            + "http://127.0.0.1:9/realms/nexus/protocol/openid-connect/certs")
class IdentityProviderOutageIntegrationTest {

  private final HttpProbe http;
  private final ListAppender<ILoggingEvent> problemLog = new ListAppender<>();
  private final ListAppender<ILoggingEvent> containerLog = new ListAppender<>();

  IdentityProviderOutageIntegrationTest(@Value("${local.server.port}") int port) {
    this.http = new HttpProbe(port);
  }

  @BeforeEach
  void captureLogs() {
    problemLog.start();
    logger(ProblemLogger.class.getName()).addAppender(problemLog);
    containerLog.start();
    logger(SERVLET_CONTAINER).addAppender(containerLog);
  }

  @AfterEach
  void releaseLogs() {
    logger(ProblemLogger.class.getName()).detachAppender(problemLog);
    problemLog.stop();
    logger(SERVLET_CONTAINER).detachAppender(containerLog);
    containerLog.stop();
  }

  @Test
  void tokenThatCannotBeVerifiedIsReportedAsATemporaryOutage() {
    HttpResponse<String> response =
        http.getWithBearerToken("/api/v1/anything", TestIdentityProvider.shared().validToken());

    assertThat(response.statusCode()).isEqualTo(503);
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.code()).isEqualTo("platform.dependency_unavailable");
    assertThat(problem.rawBody()).doesNotContain("127.0.0.1", "certs", "JWK", "Jwt");
    // O token pode ser válido: o cliente tem de repetir, e não se autenticar de novo.
    assertThat(response.headers().allValues("WWW-Authenticate")).isEmpty();
  }

  @Test
  void outageIsLoggedOnceByTheApplicationAndNeverByTheContainer() {
    HttpResponse<String> response =
        http.getWithBearerToken("/api/v1/anything", TestIdentityProvider.shared().validToken());

    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problemLog.list).hasSize(1);
    ILoggingEvent entry = problemLog.list.get(0);
    assertThat(entry.getLevel()).isEqualTo(Level.ERROR);
    assertThat(entry.getFormattedMessage())
        .startsWith("HTTP problem status=503 code=platform.dependency_unavailable");
    assertThat(entry.getMDCPropertyMap()).containsEntry("correlationId", problem.correlationId());
    assertThat(containerLog.list)
        .filteredOn(event -> event.getLevel().isGreaterOrEqual(Level.WARN))
        .as("failures logged by the servlet container")
        .isEmpty();
  }

  /** Requisições sem credencial nunca precisaram das chaves e são recusadas como sempre. */
  @Test
  void anonymousRequestIsStillAskedToAuthenticate() {
    HttpResponse<String> response = http.get("/api/v1/anything");

    assertThat(response.statusCode()).isEqualTo(401);
    assertThat(ProblemDocument.of(response).code()).isEqualTo("auth.authentication_required");
  }

  @Test
  void readinessDoesNotDependOnTheIdentityProvider() {
    HttpResponse<String> response = http.get("/actuator/health/readiness");

    assertThat(response.statusCode()).isEqualTo(200);
  }

  /**
   * O pai de todo logger que o contêiner de servlets embutido usa no processamento de requisições.
   */
  private static final String SERVLET_CONTAINER = "org.apache.catalina";

  private static Logger logger(String name) {
    return (Logger) LoggerFactory.getLogger(name);
  }
}

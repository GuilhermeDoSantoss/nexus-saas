package com.guilhermedosantoss.nexus.bootstrap.security;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.core.read.ListAppender;
import com.guilhermedosantoss.nexus.testsupport.HttpProbe;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.ProblemDocument;
import com.guilhermedosantoss.nexus.testsupport.ScriptedIdentityProvider;
import com.guilhermedosantoss.nexus.testsupport.ScriptedIdentityProvider.Behaviour;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * A busca de chaves quando o provedor responde com um erro ({@code SEC-06}).
 *
 * <p>O corpo dessa resposta é escrito por um sistema que a aplicação não controla. Pode levar nomes
 * internos de hosts, pilhas de chamadas ou, atrás de um proxy mal configurado, dados de
 * requisições. Não pode chegar a quem chama nem ao log: a falha é descrita pelo tipo dela (conexão,
 * tempo esgotado, status HTTP, documento inválido), nunca pelo que o provedor enviou. Antes da
 * correção, a exceção do cliente HTTP, registrada como a causa do 503, citava o corpo ao pé da
 * letra.
 */
@IntegrationTest
class IdentityProviderErrorResponseIntegrationTest {

  private static final String ROUTE = "/api/v1/provider-error-probe";

  private static final ScriptedIdentityProvider PROVIDER = startFailing();

  private final HttpProbe http;
  private final ListAppender<ILoggingEvent> log = new ListAppender<>();

  IdentityProviderErrorResponseIntegrationTest(@Value("${local.server.port}") int port) {
    this.http = new HttpProbe(port);
  }

  @DynamicPropertySource
  static void keySetLocation(DynamicPropertyRegistry registry) {
    registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri", PROVIDER::jwkSetUri);
  }

  @AfterAll
  static void stopProvider() {
    PROVIDER.close();
  }

  @BeforeEach
  void captureEveryLogEntry() {
    log.start();
    root().addAppender(log);
  }

  @AfterEach
  void releaseLog() {
    root().detachAppender(log);
    log.stop();
  }

  @Test
  void theProviderErrorBodyReachesNeitherTheCallerNorTheLog() {
    HttpResponse<String> response = http.getWithBearerToken(ROUTE, PROVIDER.validToken());

    assertThat(response.statusCode()).isEqualTo(503);
    assertThat(ProblemDocument.of(response).code()).isEqualTo("platform.dependency_unavailable");
    assertThat(response.body()).doesNotContain(ScriptedIdentityProvider.ERROR_BODY_MARKER);
    assertThat(PROVIDER.keySetRequests()).isEqualTo(1);
    assertThat(log.list).as("log entries written while answering").isNotEmpty();
    assertThat(everythingLogged())
        .as("messages and exception chains written to the log")
        .noneMatch(text -> text.contains(ScriptedIdentityProvider.ERROR_BODY_MARKER));
  }

  /**
   * As mensagens formatadas mais toda mensagem de toda cadeia de exceções, inclusive as suprimidas.
   */
  private List<String> everythingLogged() {
    List<String> texts = new ArrayList<>();
    for (ILoggingEvent event : log.list) {
      texts.add(event.getFormattedMessage());
      collect(event.getThrowableProxy(), texts);
    }
    return texts;
  }

  private static void collect(IThrowableProxy throwable, List<String> texts) {
    if (throwable == null) {
      return;
    }
    texts.add(throwable.getClassName() + ": " + throwable.getMessage());
    collect(throwable.getCause(), texts);
    for (IThrowableProxy suppressed : throwable.getSuppressed()) {
      collect(suppressed, texts);
    }
  }

  private static Logger root() {
    return (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
  }

  private static ScriptedIdentityProvider startFailing() {
    ScriptedIdentityProvider provider = ScriptedIdentityProvider.start();
    provider.behave(Behaviour.FAIL_WITH_BODY);
    return provider;
  }
}

package com.guilhermedosantoss.nexus.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.testsupport.HttpProbe;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;

/**
 * Prova que a aplicação inicia com a configuração de produção dela contra um PostgreSQL real e que
 * as sondas operacionais se comportam como os orquestradores esperam.
 */
@IntegrationTest
class ApplicationHealthIntegrationTest {

  private final HttpProbe http;

  ApplicationHealthIntegrationTest(@Value("${local.server.port}") int port) {
    this.http = new HttpProbe(port);
  }

  /** O endpoint é anônimo: listar os componentes revelaria a topologia interna. */
  @Test
  void aggregateHealthIsPublicAndRevealsNoInternals() {
    HttpResponse<String> response = http.get("/actuator/health");

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.body())
        .contains("\"status\":\"UP\"")
        .doesNotContain("components", "details", "db", "diskSpace");
  }

  /**
   * A sonda de vida responde "este processo deve ser reiniciado?". Ela mantém o grupo padrão do
   * Spring Boot (só o estado do processo): se o banco fizesse parte dela, uma indisponibilidade
   * dele faria o orquestrador reiniciar instâncias saudáveis sem parar. A dependência é da sonda de
   * prontidão, abaixo.
   */
  @Test
  void livenessProbeReportsUpWithoutDependingOnExternalSystems() {
    HttpResponse<String> response = http.get("/actuator/health/liveness");

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.body()).contains("\"status\":\"UP\"");
  }

  /**
   * A sonda de prontidão responde "esta instância pode receber tráfego?". O profile de integração
   * mostra só os componentes deste grupo, para o teste poder provar quais indicadores a controlam.
   */
  @Test
  void readinessProbeIsGatedByTheDatabase() {
    HttpResponse<String> response = http.get("/actuator/health/readiness");

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.body())
        .contains("\"status\":\"UP\"")
        .contains("\"db\":{\"status\":\"UP\"")
        .contains("\"readinessState\":{\"status\":\"UP\"");
  }
}

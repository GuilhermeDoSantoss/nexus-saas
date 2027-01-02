package com.guilhermedosantoss.nexus.bootstrap.error;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.bootstrap.web.ApiResponseHeaders;
import com.guilhermedosantoss.nexus.testsupport.HttpProbe;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.ProblemDocument;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;

/**
 * Requisições recusadas antes de uma cadeia de segurança entrar em cena: pelo próprio contêiner de
 * servlets e pelo firewall HTTP.
 *
 * <p>Nas primeiras, nenhum filtro e nenhum controller rodam, então a aplicação não tem como
 * responder. Quem responde é o relatório de erro do contêiner ({@link
 * ContainerProblemReportValve}), no formato de erro da aplicação e com os cabeçalhos de segurança
 * da API: antes dele, estas respostas eram a página HTML do Tomcat, sem nenhum cabeçalho de
 * segurança (encontrado pela campanha adversarial, {@code SEC-03}). Seja qual for o formato, a
 * resposta não revela nada (nem versão do servidor, nem pilha de chamadas, nem classe da exceção).
 *
 * <p>Um socket direto é usado onde um cliente HTTP se recusaria a enviar a requisição.
 */
@IntegrationTest
class ContainerLevelRejectionIntegrationTest {

  private static final String REJECTIONS_METER = "nexus.http.problems";

  private final HttpProbe http;
  private final MeterRegistry meters;

  ContainerLevelRejectionIntegrationTest(
      @Value("${local.server.port}") int port, @Autowired MeterRegistry meters) {
    this.http = new HttpProbe(port);
    this.meters = meters;
  }

  /**
   * Um bloco de cabeçalhos acima do limite do contêiner (8 KB) e uma barra codificada no caminho
   * são recusados enquanto o Tomcat lê a requisição: a resposta é o Problem Details da aplicação,
   * com um identificador de correlação no corpo e no cabeçalho, todos os cabeçalhos de segurança da
   * API e uma contagem na métrica de problemas.
   */
  @Test
  void requestsRefusedWhileBeingReadGetTheErrorContractAndTheSecurityHeaders() {
    double before = rejections();

    HttpResponse<String> oversizedHeaders =
        http.exchange("GET", "/app/api/v1/session", Map.of("X-Padding", "a".repeat(20_000)), null);
    HttpResponse<String> encodedSlash = http.get("/api/v1/organizations/a%2Fb/projects");

    for (HttpResponse<String> response : List.of(oversizedHeaders, encodedSlash)) {
      assertThat(response.statusCode()).isEqualTo(400);
      ProblemDocument problem = ProblemDocument.of(response);
      assertThat(problem.type()).isEqualTo("/problems/bad-request");
      assertThat(problem.code()).isEqualTo("request.rejected");
      assertSecurityHeaders(response);
    }
    assertThat(ProblemDocument.of(encodedSlash).instance())
        .isEqualTo("/api/v1/organizations/a%2Fb/projects");
    assertThat(rejections() - before).isEqualTo(2.0);
  }

  /**
   * Proteção contra afastamento: os cabeçalhos que o relatório do contêiner escreve são os que as
   * cadeias de segurança escrevem nas respostas delas, comparados numa recusa real de uma cadeia
   * (uma chamada anônima à API de integração).
   */
  @Test
  void theContainerReportWritesTheSameSecurityHeadersAsTheChains() {
    HttpResponse<String> refusedByAChain = http.get("/api/v1/organizations");

    assertThat(refusedByAChain.statusCode()).isEqualTo(401);
    assertSecurityHeaders(refusedByAChain);
  }

  /**
   * O firewall HTTP recusa uma requisição antes de uma cadeia de segurança ser escolhida, então
   * nenhuma escreve os cabeçalhos dela. A recusa já saiu sem nenhum deles.
   */
  @Test
  void aRefusalOfTheFirewallCarriesTheSecurityHeadersToo() {
    HttpResponse<String> refusedByTheFirewall = http.get("/api/v1/organizations;a=b");

    assertThat(refusedByTheFirewall.statusCode()).isEqualTo(400);
    assertThat(ProblemDocument.of(refusedByTheFirewall).code()).isEqualTo("request.rejected");
    assertSecurityHeaders(refusedByTheFirewall);
  }

  private static void assertSecurityHeaders(HttpResponse<String> response) {
    ApiResponseHeaders.outsideTheSecurityChains()
        .forEach((name, value) ->
            assertThat(response.headers().firstValue(name)).as(name).hasValue(value));
  }

  private double rejections() {
    Counter counter =
        meters.find(REJECTIONS_METER).tags("status", "400", "code", "request.rejected").counter();
    return counter == null ? 0 : counter.count();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        // Codificação percentual inválida no alvo da requisição.
        "GET /api/v1/%zz HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n",
        // Caractere que não é permitido num alvo de requisição.
        "GET /api/v1/a|b HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n",
        // Nem chega a ser uma linha de requisição HTTP.
        "NOT-HTTP\r\n\r\n"
      })
  void malformedRequestIsRefusedWithoutRevealingTheServer(String rawRequest) {
    String response = http.sendRaw(rawRequest);

    assertThat(response).startsWith("HTTP/1.1 400");
    assertThat(response)
        .doesNotContainIgnoringCase("tomcat")
        .doesNotContain("Exception", "\tat ", "org.apache", "org.springframework");
  }
}

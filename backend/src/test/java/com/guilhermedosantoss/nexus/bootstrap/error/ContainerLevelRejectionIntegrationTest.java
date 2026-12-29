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
 * Requests refused before a security chain is involved: by the servlet container itself, and by the
 * HTTP firewall.
 *
 * <p>For the first ones no filter and no controller runs, so the application cannot answer. The
 * container's own error report ({@link ContainerProblemReportValve}) does, in the application's
 * error format and with the API security headers: before it, these answers were Tomcat's HTML page
 * without any security header (found by the adversarial campaign, {@code SEC-03}). Whatever the
 * format, the response reveals nothing (no server version, no stack trace, no exception class).
 *
 * <p>A raw socket is used where an HTTP client would refuse to send the request.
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
   * A header block above the container's limit (8 KB) and an encoded slash in the path are refused
   * while Tomcat reads the request: the answer is the application's problem document, with a
   * correlation id in the body and in the header, every API security header, and one count in the
   * problems metric.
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
   * Drift guard: the headers the container report writes are the ones the security chains write on
   * their own answers, compared on a real refusal of a chain (an anonymous call to the integration
   * API).
   */
  @Test
  void theContainerReportWritesTheSameSecurityHeadersAsTheChains() {
    HttpResponse<String> refusedByAChain = http.get("/api/v1/organizations");

    assertThat(refusedByAChain.statusCode()).isEqualTo(401);
    assertSecurityHeaders(refusedByAChain);
  }

  /**
   * The HTTP firewall refuses a request before a security chain is chosen, so none writes its
   * headers. The refusal used to leave without any of them.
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
        // Invalid percent-encoding in the request target.
        "GET /api/v1/%zz HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n",
        // Character that is not allowed in a request target.
        "GET /api/v1/a|b HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n",
        // Not an HTTP request line at all.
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

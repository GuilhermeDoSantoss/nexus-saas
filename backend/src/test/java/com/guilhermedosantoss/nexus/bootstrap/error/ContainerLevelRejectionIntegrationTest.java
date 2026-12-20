package com.guilhermedosantoss.nexus.bootstrap.error;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.testsupport.HttpProbe;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Value;

/**
 * Requests the servlet container refuses by itself, before the application is involved.
 *
 * <p>These requests are not valid HTTP as far as the container is concerned, so no filter and no
 * controller runs and the response cannot follow the application's error contract. What can and
 * must be guaranteed is narrower: the request is refused and the response reveals nothing (no
 * server version, no stack trace, no exception class).
 *
 * <p>A raw socket is used because an HTTP client would refuse to send such requests.
 */
@IntegrationTest
class ContainerLevelRejectionIntegrationTest {

  private final HttpProbe http;

  ContainerLevelRejectionIntegrationTest(@Value("${local.server.port}") int port) {
    this.http = new HttpProbe(port);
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

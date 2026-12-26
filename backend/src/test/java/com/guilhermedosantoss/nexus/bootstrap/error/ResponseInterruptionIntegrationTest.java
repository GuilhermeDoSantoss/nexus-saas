package com.guilhermedosantoss.nexus.bootstrap.error;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.testsupport.BrowserSession;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.TestPropertySource;

/**
 * A response that stops after it started (API-06), on real sockets against the real container.
 *
 * <ul>
 *   <li>The client disconnects in the middle of a long response: the application does not answer it
 *       with an error document (there is nobody to read it), does not log it as a server error and
 *       does not record it as a 5xx in the HTTP metrics, so the server error rate measures only the
 *       application's own failures.
 *   <li>The application fails after the response started: the client receives the bytes already
 *       sent and nothing else, never a second body (an error document appended to a half-written
 *       one would be unreadable JSON), and the connection is closed so the client sees the
 *       truncation.
 * </ul>
 */
@IntegrationTest
@TestPropertySource(properties = "nexus.test.response-interruption=true")
@ExtendWith(OutputCaptureExtension.class)
class ResponseInterruptionIntegrationTest {

  private final int port;
  private final TestIdentityProvider identityProvider = TestIdentityProvider.shared();
  @Autowired private MeterRegistry meters;

  ResponseInterruptionIntegrationTest(@Value("${local.server.port}") int port) {
    this.port = port;
  }

  @Test
  void aClientThatDisconnectsIsNeitherAnsweredNorCountedAsAServerError(CapturedOutput output)
      throws Exception {
    String cookie = sessionCookie();

    try (Socket socket = new Socket(InetAddress.getLoopbackAddress(), port)) {
      socket.setSoTimeout(10_000);
      send(socket, ResponseInterruptionTestController.LONG, cookie, false);
      InputStream in = socket.getInputStream();
      byte[] buffer = new byte[8192];
      int read = 0;
      while (read < 256 * 1024) {
        int chunk = in.read(buffer);
        assertThat(chunk).isPositive();
        read += chunk;
      }
      // Abortive close: the server's next write fails at once instead of filling the buffers.
      socket.setSoLinger(true, 0);
    }

    Timer request = awaitRecordedRequest(ResponseInterruptionTestController.LONG);
    assertThat(request.getId().getTag("outcome")).isNotEqualTo("SERVER_ERROR");
    assertThat(request.getId().getTag("status")).doesNotStartWith("5");
    // No problem was logged for this request: the server did not fail, the client left.
    assertThat(output.getAll()).doesNotContain("route=" + ResponseInterruptionTestController.LONG);
  }

  @Test
  void aFailureAfterTheResponseStartedSendsNoSecondBody() throws Exception {
    String cookie = sessionCookie();
    String response;
    try (Socket socket = new Socket(InetAddress.getLoopbackAddress(), port)) {
      socket.setSoTimeout(10_000);
      send(socket, ResponseInterruptionTestController.FAILS_AFTER_START, cookie, true);
      response = new String(socket.getInputStream().readAllBytes(), StandardCharsets.ISO_8859_1);
    }

    assertThat(response).startsWith("HTTP/1.1 200");
    assertThat(response).contains("{\"partial\":");
    assertThat(response).doesNotContain("\"code\"").doesNotContain("problem+json");
    assertThat(response.split("HTTP/1.1 ", -1)).hasSize(2);
    // The chunked body is never terminated: the connection closes, so the client sees that the
    // response is incomplete instead of taking the partial document for a whole one.
    assertThat(response).doesNotEndWith("0\r\n\r\n");
  }

  private String sessionCookie() {
    BrowserSession browser = new BrowserSession(port);
    browser.signIn(identityProvider, "interruption-" + UUID.randomUUID());
    return BrowserSession.SESSION_COOKIE
        + "="
        + browser.cookie(BrowserSession.SESSION_COOKIE).orElseThrow();
  }

  private static void send(Socket socket, String path, String cookie, boolean close)
      throws IOException {
    OutputStream out = socket.getOutputStream();
    out.write(
        ("GET "
                + path
                + " HTTP/1.1\r\nHost: localhost\r\nCookie: "
                + cookie
                + "\r\n"
                + (close ? "Connection: close\r\n" : "")
                + "\r\n")
            .getBytes(StandardCharsets.ISO_8859_1));
    out.flush();
  }

  // The HTTP observation is recorded when the server finishes the request, a moment after the
  // client went away.
  private Timer awaitRecordedRequest(String uri) throws InterruptedException {
    Instant deadline = Instant.now().plus(Duration.ofSeconds(15));
    while (Instant.now().isBefore(deadline)) {
      Collection<Timer> timers = meters.find("http.server.requests").tag("uri", uri).timers();
      if (!timers.isEmpty()) {
        return timers.iterator().next();
      }
      Thread.sleep(100);
    }
    throw new AssertionError("no HTTP observation recorded for " + uri);
  }
}

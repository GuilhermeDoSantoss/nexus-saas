package com.guilhermedosantoss.nexus.bootstrap.error;

import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Two test-only routes that start a response and then stop it (API-06): one writes far more than a
 * client will read, so the client can disconnect in the middle; the other writes the start of a
 * body and then fails. No production route streams today, so the behaviour of the error handling in
 * those two situations is proved against these.
 *
 * <p>Present only in the context that sets {@code nexus.test.response-interruption=true}, under
 * {@code /app/test-support/}: the browser chain protects it like any browser route (a session is
 * required), and it is outside the paths the OpenAPI generator documents.
 */
@RestController
@ConditionalOnProperty(name = "nexus.test.response-interruption", havingValue = "true")
class ResponseInterruptionTestController {

  static final String LONG = "/app/test-support/long-response";
  static final String FAILS_AFTER_START = "/app/test-support/fails-after-start";

  /** About 256 MB in 64 KB chunks: far more than any socket buffer holds. */
  @GetMapping(LONG)
  void longResponse(HttpServletResponse response) throws IOException {
    response.setContentType("application/json");
    ServletOutputStream out = response.getOutputStream();
    byte[] chunk = new byte[64 * 1024];
    java.util.Arrays.fill(chunk, (byte) ' ');
    out.write('[');
    for (int i = 0; i < 4096; i++) {
      out.write(chunk);
      out.flush();
    }
    out.write(']');
  }

  /** The start of a document is sent (the response is committed), then the handler fails. */
  @GetMapping(FAILS_AFTER_START)
  void failsAfterStart(HttpServletResponse response) throws IOException {
    response.setContentType("application/json");
    response.getOutputStream().write("{\"partial\":".getBytes(StandardCharsets.UTF_8));
    response.flushBuffer();
    throw new IllegalStateException("failure after the response started");
  }
}

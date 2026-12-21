package com.guilhermedosantoss.nexus.bootstrap.observability;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/**
 * Behaviour of the correlation id at the edge: which inbound values are trusted, where the id is
 * visible while a request is served and, above all, that nothing of it survives the request.
 */
class CorrelationIdFilterTest {

  private static final String UUID_FORMAT =
      "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";

  private final CorrelationIdFilter filter = new CorrelationIdFilter();
  private final MockHttpServletRequest request = new MockHttpServletRequest("GET", "/any");
  private final MockHttpServletResponse response = new MockHttpServletResponse();

  @AfterEach
  void logContextIsCleanForTheNextTest() {
    MDC.clear();
  }

  @Test
  void generatesAnIdWhenTheCallerSendsNone() throws Exception {
    AtomicReference<String> seenByTheApplication = new AtomicReference<>();

    filter.doFilter(request, response, capturingLogContext(seenByTheApplication));

    String correlationId = response.getHeader(CorrelationId.HEADER);
    assertThat(correlationId).matches(UUID_FORMAT);
    assertThat(seenByTheApplication).hasValue(correlationId);
    assertThat(CorrelationId.of(request)).hasValue(correlationId);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "0f8fad5b-d9cb-469f-a165-70867728950e",
        "01HV7Z9X8QK3M5N7P9R1T3V5X7",
        "gateway.req_2026-12-20.000042",
        "abcdefgh"
      })
  void keepsAWellFormedInboundId(String inbound) throws Exception {
    request.addHeader(CorrelationId.HEADER, inbound);

    filter.doFilter(request, response, (req, res) -> {});

    assertThat(response.getHeader(CorrelationId.HEADER)).isEqualTo(inbound);
  }

  /**
   * The inbound header is attacker-controlled and is written to logs and responses. Values that are
   * too short, too long, or contain anything able to break a log line, a JSON string or an HTTP
   * header (whitespace, line breaks, quotes, markup, separators) are replaced, never passed through
   * and never a reason to refuse the request.
   */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "short",
        "has space inside",
        "line\nbreak-injected-entry",
        "carriage\rreturn-injected",
        "quote\"-breaks-json-string",
        "<script>alert(1)</script>",
        "semi;colon;separated;value",
        "-starts-with-separator",
        "accentuated-çãé-value",
        "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
      })
  void replacesAHostileOrMalformedInboundId(String inbound) throws Exception {
    request.addHeader(CorrelationId.HEADER, inbound);

    filter.doFilter(request, response, (req, res) -> {});

    assertThat(response.getHeader(CorrelationId.HEADER)).isNotEqualTo(inbound).matches(UUID_FORMAT);
  }

  /**
   * Request threads are pooled. If the id stayed in the logging context after the request, the
   * thread would stamp it on whatever it logs next, attributing entries to the wrong request.
   */
  @Test
  void leavesNothingInTheLogContextAfterTheRequest() throws Exception {
    filter.doFilter(request, response, (req, res) -> {});

    assertThat(MDC.get(CorrelationId.MDC_KEY)).isNull();
  }

  /** Same guarantee on the failure path, which is where a missing {@code finally} would show. */
  @Test
  void leavesNothingInTheLogContextWhenTheRequestFails() {
    FilterChain failing =
        (req, res) -> {
          throw new ServletException("downstream failure");
        };

    assertThatThrownBy(() -> filter.doFilter(request, response, failing))
        .isInstanceOf(ServletException.class);

    assertThat(MDC.get(CorrelationId.MDC_KEY)).isNull();
  }

  @Test
  void consecutiveRequestsOnTheSameThreadGetDifferentIds() throws Exception {
    MockHttpServletResponse secondResponse = new MockHttpServletResponse();

    filter.doFilter(request, response, (req, res) -> {});
    filter.doFilter(new MockHttpServletRequest("GET", "/any"), secondResponse, (req, res) -> {});

    assertThat(secondResponse.getHeader(CorrelationId.HEADER))
        .isNotNull()
        .isNotEqualTo(response.getHeader(CorrelationId.HEADER));
  }

  /**
   * The container renders some errors in a second pass over the same request (dispatcher type
   * ERROR), after the first pass cleared the logging context. The error must keep the id of the
   * original request, otherwise the response the caller sees could not be matched to its logs.
   */
  @Test
  void errorDispatchReusesTheIdOfTheOriginalRequest() throws Exception {
    filter.doFilter(request, response, (req, res) -> {});
    String original = response.getHeader(CorrelationId.HEADER);

    request.setDispatcherType(DispatcherType.ERROR);
    MockHttpServletResponse errorResponse = new MockHttpServletResponse();
    AtomicReference<String> seenWhileRenderingTheError = new AtomicReference<>();
    filter.doFilter(request, errorResponse, capturingLogContext(seenWhileRenderingTheError));

    assertThat(seenWhileRenderingTheError).hasValue(original);
    assertThat(errorResponse.getHeader(CorrelationId.HEADER)).isEqualTo(original);
    assertThat(MDC.get(CorrelationId.MDC_KEY)).isNull();
  }

  private static FilterChain capturingLogContext(AtomicReference<String> target) {
    return new FilterChain() {
      @Override
      public void doFilter(jakarta.servlet.ServletRequest req, jakarta.servlet.ServletResponse res)
          throws IOException, ServletException {
        target.set(MDC.get(CorrelationId.MDC_KEY));
      }
    };
  }
}

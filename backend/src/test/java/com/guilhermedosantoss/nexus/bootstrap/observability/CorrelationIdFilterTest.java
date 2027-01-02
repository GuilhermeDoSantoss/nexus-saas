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
 * O comportamento do identificador de correlação na borda: quais valores recebidos são aceitos,
 * onde ele fica visível enquanto uma requisição é atendida e, sobretudo, que nada dele sobrevive à
 * requisição.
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
   * O cabeçalho recebido é controlado por quem ataca e é escrito em logs e respostas. Valores
   * curtos demais, longos demais, ou com qualquer coisa capaz de quebrar uma linha de log, um texto
   * JSON ou um cabeçalho HTTP (espaços, quebras de linha, aspas, marcação, separadores) são
   * substituídos, nunca repassados e nunca um motivo para recusar a requisição.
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
   * As threads de requisição são reaproveitadas. Se o identificador ficasse no contexto de log
   * depois da requisição, a thread o carimbaria no que registrasse a seguir, atribuindo entradas à
   * requisição errada.
   */
  @Test
  void leavesNothingInTheLogContextAfterTheRequest() throws Exception {
    filter.doFilter(request, response, (req, res) -> {});

    assertThat(MDC.get(CorrelationId.MDC_KEY)).isNull();
  }

  /** A mesma garantia no caminho de falha, que é onde a falta de um {@code finally} apareceria. */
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
   * O contêiner monta alguns erros numa segunda passagem sobre a mesma requisição (despacho ERROR),
   * depois de a primeira ter limpado o contexto de log. O erro tem de manter o identificador da
   * requisição original, ou a resposta que quem chama vê não poderia ser ligada aos logs dela.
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

package com.guilhermedosantoss.nexus.bootstrap.observability;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.TraceFlags;
import io.opentelemetry.api.trace.TraceState;
import io.opentelemetry.sdk.common.CompletableResultCode;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.data.EventData;
import io.opentelemetry.sdk.trace.data.LinkData;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;
import io.opentelemetry.sdk.trace.export.SpanExporter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.micrometer.observation.autoconfigure.ObservationAutoConfiguration;
import org.springframework.boot.micrometer.tracing.autoconfigure.MicrometerTracingAutoConfiguration;
import org.springframework.boot.micrometer.tracing.opentelemetry.autoconfigure.OpenTelemetryTracingAutoConfiguration;
import org.springframework.boot.opentelemetry.autoconfigure.OpenTelemetrySdkAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/**
 * O que sai da aplicação num trace: a mensagem e a pilha de uma exceção levam o que a biblioteca
 * citou, e passam pelo mesmo mascaramento dos logs (OBS-03). Amostras sintéticas.
 */
class RedactingSpanExporterTest {

  private static final AttributeKey<String> MESSAGE = AttributeKey.stringKey("exception.message");
  private static final AttributeKey<String> STACK = AttributeKey.stringKey("exception.stacktrace");

  private final RecordingExporter sent = new RecordingExporter();

  @Test
  void theExceptionOfASpanLeavesWithoutPersonalData() {
    SpanData span =
        export(started ->
            started.recordException(
                new IllegalStateException("provider said {\"tax_id\":\"12345678909\"}")));

    EventData exception = span.getEvents().getFirst();
    assertThat(exception.getName()).isEqualTo("exception");
    assertThat(exception.getAttributes().get(MESSAGE))
        .isEqualTo("provider said {\"tax_id\":\"[REDACTED]\"}");
    assertThat(exception.getAttributes().get(STACK))
        .contains("IllegalStateException", "RedactingSpanExporterTest")
        .doesNotContain("12345678909");
  }

  @Test
  void theAttributesAndTheDescriptionOfTheResultAreRedactedToo() {
    SpanData span =
        export(started ->
            started
                .setAttribute("note", "payer joana@example.com")
                .setAttribute(AttributeKey.stringArrayKey("notes"), List.of("cpf=1", "kept"))
                .setAttribute("attempt", 2L)
                .setStatus(StatusCode.ERROR, "token=canary-value"));

    assertThat(span.getAttributes().get(AttributeKey.stringKey("note")))
        .isEqualTo("payer j***@example.com");
    assertThat(span.getAttributes().get(AttributeKey.stringArrayKey("notes")))
        .containsExactly("cpf=[REDACTED]", "kept");
    assertThat(span.getAttributes().get(AttributeKey.longKey("attempt"))).isEqualTo(2L);
    assertThat(span.getStatus().getStatusCode()).isEqualTo(StatusCode.ERROR);
    assertThat(span.getStatus().getDescription()).isEqualTo("token=[REDACTED]");
  }

  /**
   * O valor de um atributo não diz o que é: quem diz é o nome. Um cabeçalho capturado chega como
   * {@code http.request.header.authorization}, e um documento curto não tem forma nenhuma.
   */
  @Test
  void theNameOfAnAttributeSaysThatItsValueIsASecret() {
    AttributeKey<List<String>> header =
        AttributeKey.stringArrayKey("http.request.header.authorization");
    SpanData span =
        export(started ->
            started
                .setAttribute("payer.tax_id", "123")
                .setAttribute(header, List.of("Basic canary-value", "canary-value"))
                .setAttribute("http.request.header.cookie", "theme=dark")
                .setAttribute("http.route", "/app/api/v1/session"));

    assertThat(span.getAttributes().get(AttributeKey.stringKey("payer.tax_id")))
        .isEqualTo("[REDACTED]");
    assertThat(span.getAttributes().get(header)).containsExactly("[REDACTED]", "[REDACTED]");
    assertThat(span.getAttributes().get(AttributeKey.stringKey("http.request.header.cookie")))
        .isEqualTo("[REDACTED]");
    assertThat(span.getAttributes().get(AttributeKey.stringKey("http.route")))
        .isEqualTo("/app/api/v1/session");
  }

  /** Um evento pode ter texto livre no nome, e uma ligação com outro trace tem atributos. */
  @Test
  void theEventsAndTheLinksAreRedactedToo() {
    SpanData span =
        export(started ->
            started
                .addEvent("retry for joana@example.com")
                .addLink(
                    SpanContext.create(
                        "0af7651916cd43dd8448eb211c80319c",
                        "b7ad6b7169203331",
                        TraceFlags.getSampled(),
                        TraceState.getDefault()),
                    Attributes.of(AttributeKey.stringKey("reason"), "cpf=1")));

    assertThat(span.getEvents().getFirst().getName()).isEqualTo("retry for j***@example.com");
    LinkData link = span.getLinks().getFirst();
    assertThat(link.getSpanContext().getTraceId()).isEqualTo("0af7651916cd43dd8448eb211c80319c");
    assertThat(link.getAttributes().get(AttributeKey.stringKey("reason")))
        .isEqualTo("cpf=[REDACTED]");
  }

  /** O que liga o span ao resto do trace não muda: só o texto livre passa pelo mascaramento. */
  @Test
  void whatIdentifiesTheSpanIsKept() {
    SpanData span = export(started -> {});

    assertThat(span.getName()).isEqualTo("http get /app/api/v1/session");
    assertThat(span.getSpanContext().isValid()).isTrue();
    assertThat(span.hasEnded()).isTrue();
  }

  @Test
  void theEndOfTheApplicationReachesTheRealExporter() {
    RedactingSpanExporter exporter = new RedactingSpanExporter(sent);

    assertThat(exporter.flush().isSuccess()).isTrue();
    assertThat(exporter.shutdown().isSuccess()).isTrue();

    assertThat(sent.calls).containsExactly("flush", "shutdown");
  }

  /**
   * A cadeia de verdade, montada pelo Spring Boot: uma exceção que atravessa uma observação chega
   * ao exportador, e chega mascarada. É o que falha se o framework deixar de usar o exportador que
   * a configuração envolve.
   */
  @Test
  void anExceptionObservedByTheFrameworkLeavesRedacted() {
    new ApplicationContextRunner()
        .withConfiguration(
            AutoConfigurations.of(
                OpenTelemetrySdkAutoConfiguration.class,
                OpenTelemetryTracingAutoConfiguration.class,
                MicrometerTracingAutoConfiguration.class,
                ObservationAutoConfiguration.class))
        .withUserConfiguration(ObservabilityConfiguration.class)
        .withPropertyValues("management.tracing.sampling.probability=1.0")
        .withBean("exporter", SpanExporter.class, () -> sent)
        .run(context -> {
          Observation observed =
              Observation.start("charge", context.getBean(ObservationRegistry.class));
          observed.error(new IllegalStateException("refused for cpf 123.456.789-09"));
          observed.stop();
          context.getBean(SdkTracerProvider.class).forceFlush().join(10, TimeUnit.SECONDS);
        });

    assertThat(sent.spans).hasSize(1);
    assertThat(sent.spans.getFirst().getEvents().getFirst().getAttributes().get(MESSAGE))
        .isEqualTo("refused for cpf [REDACTED]");
  }

  private SpanData export(Consumer<Span> work) {
    try (SdkTracerProvider provider =
        SdkTracerProvider.builder()
            .addSpanProcessor(SimpleSpanProcessor.create(new RedactingSpanExporter(sent)))
            .build()) {
      Span span = provider.get("test").spanBuilder("http get /app/api/v1/session").startSpan();
      work.accept(span);
      span.end();
    }
    return sent.spans.getFirst();
  }

  /** Guarda o que chegaria ao coletor. */
  private static final class RecordingExporter implements SpanExporter {

    private final List<SpanData> spans = new ArrayList<>();
    private final List<String> calls = new ArrayList<>();

    @Override
    public CompletableResultCode export(Collection<SpanData> batch) {
      spans.addAll(batch);
      return CompletableResultCode.ofSuccess();
    }

    @Override
    public CompletableResultCode flush() {
      calls.add("flush");
      return CompletableResultCode.ofSuccess();
    }

    @Override
    public CompletableResultCode shutdown() {
      calls.add("shutdown");
      return CompletableResultCode.ofSuccess();
    }
  }
}

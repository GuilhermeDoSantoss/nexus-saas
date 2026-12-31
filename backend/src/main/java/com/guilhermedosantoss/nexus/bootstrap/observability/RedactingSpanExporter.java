package com.guilhermedosantoss.nexus.bootstrap.observability;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.AttributeType;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.common.AttributesBuilder;
import io.opentelemetry.sdk.common.CompletableResultCode;
import io.opentelemetry.sdk.trace.data.DelegatingSpanData;
import io.opentelemetry.sdk.trace.data.EventData;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.data.StatusData;
import io.opentelemetry.sdk.trace.export.SpanExporter;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

/**
 * Aplica {@link SensitiveDataRedactor} a todo texto de um span antes de ele sair da aplicação
 * (OBS-03): atributos, eventos e a descrição do resultado.
 *
 * <p>Por que existe: a instrumentação grava no span a mensagem e a pilha de toda exceção que
 * atravessa uma requisição, uma tarefa agendada ou uma chamada externa. Sem este passo, o que o log
 * esconde chegaria inteiro ao Tempo, pelo outro caminho.
 *
 * <p>Por que aqui, e não num {@code SpanFilter} do Micrometer: a visão que ele dá do span mostra só
 * o nome de um evento, e é nos atributos do evento que a mensagem da exceção fica. No coletor seria
 * tarde: o texto já teria saído do processo.
 *
 * <p>O nome do span, os identificadores e os instantes não mudam. O trabalho é feito na thread que
 * exporta, e nunca na da requisição.
 */
final class RedactingSpanExporter implements SpanExporter {

  private final SpanExporter delegate;

  RedactingSpanExporter(SpanExporter delegate) {
    this.delegate = Objects.requireNonNull(delegate, "delegate");
  }

  @Override
  public CompletableResultCode export(Collection<SpanData> spans) {
    return delegate.export(spans.stream().<SpanData>map(RedactedSpan::new).toList());
  }

  @Override
  public CompletableResultCode flush() {
    return delegate.flush();
  }

  @Override
  public CompletableResultCode shutdown() {
    return delegate.shutdown();
  }

  /** O span como ele sai: o mascaramento acontece uma vez, na construção. */
  private static final class RedactedSpan extends DelegatingSpanData {

    private final Attributes attributes;
    private final List<EventData> events;
    private final StatusData status;

    RedactedSpan(SpanData span) {
      super(span);
      this.attributes = redact(span.getAttributes());
      this.events = span.getEvents().stream().map(RedactedSpan::redact).toList();
      this.status =
          StatusData.create(
              span.getStatus().getStatusCode(),
              SensitiveDataRedactor.redact(span.getStatus().getDescription()));
    }

    @Override
    public Attributes getAttributes() {
      return attributes;
    }

    @Override
    public List<EventData> getEvents() {
      return events;
    }

    @Override
    public StatusData getStatus() {
      return status;
    }

    private static EventData redact(EventData event) {
      return EventData.create(
          event.getEpochNanos(),
          event.getName(),
          redact(event.getAttributes()),
          event.getTotalAttributeCount());
    }

    // Os atributos mascarados substituem os originais, que ficam com a mesma chave.
    private static Attributes redact(Attributes original) {
      AttributesBuilder redacted = original.toBuilder();
      original.forEach((key, value) -> {
        if (key.getType() == AttributeType.STRING) {
          redacted.put(key.getKey(), SensitiveDataRedactor.redact((String) value));
        } else if (key.getType() == AttributeType.STRING_ARRAY) {
          redacted.put(
              AttributeKey.stringArrayKey(key.getKey()),
              ((List<?>) value)
                  .stream().map(text -> SensitiveDataRedactor.redact((String) text)).toList());
        }
      });
      return redacted.build();
    }
  }
}

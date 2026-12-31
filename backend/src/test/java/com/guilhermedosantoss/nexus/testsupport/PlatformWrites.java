package com.guilhermedosantoss.nexus.testsupport;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.OutputStreamAppender;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.MeterRegistry;
import io.opentelemetry.sdk.common.CompletableResultCode;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.export.SpanExporter;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.slf4j.LoggerFactory;
import org.springframework.boot.logging.logback.StructuredLogEncoder;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

/**
 * Tudo o que a plataforma escreve enquanto um teste roda: o log como a imagem o escreve, os spans
 * como sairiam para o coletor, os rótulos das métricas e as linhas de todas as tabelas. É onde se
 * procura um valor que não pode ficar em lugar nenhum.
 *
 * <p>As linhas de log passam pelo mesmo codificador e pelo mesmo mascaramento da imagem: o profile
 * dos testes escreve texto simples, que provaria outra coisa.
 *
 * <p>Quem usa importa {@link Spans} e liga os traces com {@link #TRACES_ON} e {@link #EVERY_TRACE}:
 * sem isso nenhum span é gravado, e a procura neles nada provaria. Um teste também precisa conferir
 * que cada lugar foi mesmo lido, procurando o que tem de estar lá.
 */
public final class PlatformWrites implements AutoCloseable {

  public static final String TRACES_ON = "management.tracing.export.enabled=true";
  public static final String EVERY_TRACE = "management.tracing.sampling.probability=1.0";

  private final ByteArrayOutputStream log = new ByteArrayOutputStream();
  private final OutputStreamAppender<ILoggingEvent> appender = new OutputStreamAppender<>();
  private final RecordedSpans spans;
  private final SdkTracerProvider tracing;
  private final MeterRegistry meters;

  /** Começa a gravar o log; os spans são os que o contexto já recebe. */
  public PlatformWrites(RecordedSpans spans, SdkTracerProvider tracing, MeterRegistry meters) {
    this.spans = spans;
    this.tracing = tracing;
    this.meters = meters;
    LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
    StructuredLogEncoder encoder = new StructuredLogEncoder();
    encoder.setContext(context);
    encoder.setFormat("ecs");
    encoder.start();
    appender.setContext(context);
    appender.setEncoder(encoder);
    appender.setOutputStream(log);
    appender.start();
    rootLogger().addAppender(appender);
  }

  /** Para de gravar o log, que é de toda a suíte. */
  @Override
  public void close() {
    rootLogger().detachAppender(appender);
    appender.stop();
  }

  public String logged() {
    return log.toString(StandardCharsets.UTF_8);
  }

  /** Os spans encerrados até aqui, inclusive os que ainda esperavam o próximo envio. */
  public String traced() {
    tracing.forceFlush().join(10, TimeUnit.SECONDS);
    return spans.text();
  }

  public String measured() {
    return meters.getMeters().stream()
        .map(Meter::getId)
        .map(Object::toString)
        .collect(Collectors.joining("\n"));
  }

  /** As tabelas com alguma linha que cita um dos valores, em qualquer coluna. */
  public static List<String> tablesWithAny(Collection<String> values) throws SQLException {
    List<String> found = new ArrayList<>();
    try (Connection connection = PostgresTestDatabase.shared().connectAsSuperuser()) {
      List<String> tables = new ArrayList<>();
      try (ResultSet rows =
          connection
              .createStatement()
              .executeQuery("select tablename from pg_tables where schemaname = 'public'")) {
        while (rows.next()) {
          tables.add(rows.getString(1));
        }
      }
      for (String table : tables) {
        String sql =
            "select exists (select 1 from public.%s r, unnest(?::text[]) v".formatted(table)
                + " where position(v in r::text) > 0)";
        try (PreparedStatement query = connection.prepareStatement(sql)) {
          query.setArray(1, connection.createArrayOf("text", values.toArray()));
          try (ResultSet answer = query.executeQuery()) {
            answer.next();
            if (answer.getBoolean(1)) {
              found.add(table);
            }
          }
        }
      }
    }
    return found;
  }

  private static Logger rootLogger() {
    return (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
  }

  /** O destino dos spans no lugar do coletor. */
  @TestConfiguration(proxyBeanMethods = false)
  public static class Spans {

    @Bean
    RecordedSpans recordedSpans() {
      return new RecordedSpans();
    }

    /** A aplicação cobre este destino com o próprio mascaramento, como faz com o verdadeiro. */
    @Bean
    SpanExporter spanExporter(RecordedSpans recorded) {
      return recorded.exporter();
    }
  }

  /** O que chegaria ao coletor. */
  public static final class RecordedSpans {

    private final Queue<SpanData> received = new ConcurrentLinkedQueue<>();

    private String text() {
      return received.stream()
          .map(span -> span.getName() + span.getAttributes() + span.getStatus() + span.getEvents())
          .collect(Collectors.joining("\n"));
    }

    private SpanExporter exporter() {
      return new SpanExporter() {
        @Override
        public CompletableResultCode export(Collection<SpanData> spans) {
          received.addAll(spans);
          return CompletableResultCode.ofSuccess();
        }

        @Override
        public CompletableResultCode flush() {
          return CompletableResultCode.ofSuccess();
        }

        @Override
        public CompletableResultCode shutdown() {
          return CompletableResultCode.ofSuccess();
        }
      };
    }
  }
}

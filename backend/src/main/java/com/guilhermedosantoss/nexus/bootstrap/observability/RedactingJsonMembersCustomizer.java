package com.guilhermedosantoss.nexus.bootstrap.observability;

import org.springframework.boot.json.JsonWriter;
import org.springframework.boot.logging.structured.StructuredLoggingJsonMembersCustomizer;

/**
 * Applies {@link SensitiveDataRedactor} to every text value of every structured (JSON) log entry
 * (OBS-01): the message, the exception message and stack trace, and any key-value pair a logger
 * adds.
 *
 * <p>Registered with {@code logging.structured.json.customizer} rather than as a bean: the logging
 * system starts before the application context, and the first entries (startup failures, which are
 * the likeliest to quote a connection string) must be redacted too. The structured logs are also
 * the only source of the log pipeline of the observability profile (the collector reads the
 * container's standard output), so what is redacted here is redacted everywhere downstream.
 */
public final class RedactingJsonMembersCustomizer
    implements StructuredLoggingJsonMembersCustomizer<Object> {

  @Override
  public void customize(JsonWriter.Members<Object> members) {
    members.applyingValueProcessor(
        JsonWriter.ValueProcessor.of(String.class, SensitiveDataRedactor::redact));
  }
}

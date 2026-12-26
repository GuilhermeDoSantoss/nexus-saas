package com.guilhermedosantoss.nexus.bootstrap.observability;

import io.micrometer.common.KeyValue;
import io.micrometer.observation.ObservationFilter;
import org.slf4j.MDC;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.server.observation.ServerRequestObservationContext;

/**
 * Wiring of the telemetry the application adds to what Spring Boot instruments (OBS-03, OBS-07).
 */
@Configuration(proxyBeanMethods = false)
class ObservabilityConfiguration {

  /** Name of the span attribute that carries the correlation id of an HTTP request. */
  static final String CORRELATION_ID_ATTRIBUTE = "nexus.correlation_id";

  /**
   * Puts the request's correlation id on its HTTP server span, so an operator who has only the id a
   * customer quoted (from an error body or a header) finds the trace in Tempo by attribute, even
   * for a {@code 401}, which is logged at {@code DEBUG} and so not in the default logs (OBS-07,
   * item a).
   *
   * <p>A high-cardinality key value on purpose: it is recorded on the span and never becomes a
   * metric label, so the HTTP timer keeps its bounded set of series. Read from the logging context
   * that {@code CorrelationIdFilter} fills: that filter runs outside the HTTP observation filter,
   * so the id is in place when the observation stops, and only a value of the accepted format (or a
   * generated UUID) ever gets there.
   */
  @Bean
  ObservationFilter correlationIdOnServerSpans() {
    return context -> {
      String correlationId = MDC.get(CorrelationId.MDC_KEY);
      if (correlationId != null && context instanceof ServerRequestObservationContext) {
        context.addHighCardinalityKeyValue(KeyValue.of(CORRELATION_ID_ATTRIBUTE, correlationId));
      }
      return context;
    };
  }
}

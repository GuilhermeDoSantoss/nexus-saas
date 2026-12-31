package com.guilhermedosantoss.nexus.bootstrap.observability;

import io.micrometer.common.KeyValue;
import io.micrometer.observation.ObservationFilter;
import io.opentelemetry.sdk.trace.export.SpanExporter;
import org.slf4j.MDC;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.server.observation.ServerRequestObservationContext;

/** O que a aplicação acrescenta à telemetria que o Spring Boot já instrumenta (OBS-03, OBS-07). */
@Configuration(proxyBeanMethods = false)
class ObservabilityConfiguration {

  /** Nome do atributo do span que leva o correlation id de uma requisição HTTP. */
  static final String CORRELATION_ID_ATTRIBUTE = "nexus.correlation_id";

  /**
   * Põe o correlation id da requisição no span HTTP dela. Quem só tem o identificador que o cliente
   * informou (do corpo de um erro ou de um cabeçalho) acha o trace no Tempo por esse atributo,
   * mesmo num {@code 401}, que é registrado em {@code DEBUG} e não aparece nos logs padrão (OBS-07,
   * item a).
   *
   * <p>É de alta cardinalidade de propósito: fica no span e nunca vira rótulo de métrica, então o
   * temporizador HTTP mantém um conjunto limitado de séries. O valor vem do contexto de log que o
   * {@code CorrelationIdFilter} preenche. Esse filtro roda por fora do filtro de observação, e por
   * isso o identificador ainda está lá quando a observação termina; só um valor no formato aceito,
   * ou um UUID gerado, chega até ali.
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

  /**
   * Faz todo exportador de spans passar pelo mascaramento ({@link RedactingSpanExporter}).
   *
   * <p>Troca o bean depois de criado, em vez de criar o exportador aqui: assim o endereço, o tempo
   * limite e os cabeçalhos continuam sendo os da configuração do Spring Boot, e um exportador que
   * se acrescente depois já nasce coberto. O método é estático porque este componente existe antes
   * de todos os outros.
   */
  @Bean
  static BeanPostProcessor spansLeaveRedacted() {
    return new BeanPostProcessor() {
      @Override
      public Object postProcessAfterInitialization(Object bean, String name) {
        return bean instanceof SpanExporter exporter ? new RedactingSpanExporter(exporter) : bean;
      }
    };
  }
}

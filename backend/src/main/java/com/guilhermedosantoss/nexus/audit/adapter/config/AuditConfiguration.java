package com.guilhermedosantoss.nexus.audit.adapter.config;

import com.guilhermedosantoss.nexus.audit.application.port.AuditTrail;
import com.guilhermedosantoss.nexus.audit.application.usecase.DefaultRecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.audit.application.usecase.DefaultRecordAuditEventsUseCase;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventsUseCase;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Wires the audit use case to its JDBC trail. */
@Configuration(proxyBeanMethods = false)
class AuditConfiguration {

  @Bean
  RecordAuditEventUseCase recordAuditEventUseCase(AuditTrail trail) {
    return new DefaultRecordAuditEventUseCase(trail);
  }

  @Bean
  RecordAuditEventsUseCase recordAuditEventsUseCase(AuditTrail trail) {
    return new DefaultRecordAuditEventsUseCase(trail);
  }
}

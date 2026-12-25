package com.guilhermedosantoss.nexus.audit.adapter.config;

import com.guilhermedosantoss.nexus.audit.application.port.AuditTrail;
import com.guilhermedosantoss.nexus.audit.application.port.AuditTrailQueries;
import com.guilhermedosantoss.nexus.audit.application.usecase.DefaultListAuditEventsUseCase;
import com.guilhermedosantoss.nexus.audit.application.usecase.DefaultRecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.audit.application.usecase.DefaultRecordAuditEventsUseCase;
import com.guilhermedosantoss.nexus.audit.application.usecase.ListAuditEventsUseCase;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventsUseCase;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.MemberDisplayNames;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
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

  @Bean
  ListAuditEventsUseCase listAuditEventsUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      AuditTrailQueries trail,
      MemberDisplayNames names) {
    return new DefaultListAuditEventsUseCase(guard, transactions, trail, names);
  }
}

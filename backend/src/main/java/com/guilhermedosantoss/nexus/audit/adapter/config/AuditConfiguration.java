package com.guilhermedosantoss.nexus.audit.adapter.config;

import com.guilhermedosantoss.nexus.audit.application.port.AuditTrail;
import com.guilhermedosantoss.nexus.audit.application.port.AuditTrailQueries;
import com.guilhermedosantoss.nexus.audit.application.port.ProjectTrailQueries;
import com.guilhermedosantoss.nexus.audit.application.usecase.DefaultListAuditEventsUseCase;
import com.guilhermedosantoss.nexus.audit.application.usecase.DefaultReadProjectTrailUseCase;
import com.guilhermedosantoss.nexus.audit.application.usecase.DefaultRecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.audit.application.usecase.DefaultRecordAuditEventsUseCase;
import com.guilhermedosantoss.nexus.audit.application.usecase.ListAuditEventsUseCase;
import com.guilhermedosantoss.nexus.audit.application.usecase.ReadProjectTrailUseCase;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventsUseCase;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.MemberDisplayNames;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Liga os casos de uso de auditoria à trilha em JDBC. */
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

  /** O lado da trilha que o módulo {@code projects} lê, já com a permissão decidida (PRJ-06). */
  @Bean
  ReadProjectTrailUseCase readProjectTrailUseCase(ProjectTrailQueries trail) {
    return new DefaultReadProjectTrailUseCase(trail);
  }
}

package com.guilhermedosantoss.nexus.organizations.adapter.config;

import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.StartFreePlanUseCase;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.ProvisioningRequestRegistry;
import com.guilhermedosantoss.nexus.organizations.application.usecase.CreateOrganizationUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.DefaultCreateOrganizationUseCase;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantProvisioning;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires organization provisioning: the use case of this module, the provisioning transaction of
 * {@code access} (through its shared contract) and the published use cases of {@code entitlements}
 * and {@code audit}, which join the same transaction.
 */
@Configuration(proxyBeanMethods = false)
class OrganizationProvisioningConfiguration {

  @Bean
  CreateOrganizationUseCase createOrganizationUseCase(
      TenantProvisioning provisioning,
      ProvisioningRequestRegistry requests,
      OrganizationRepository organizations,
      MembershipRepository memberships,
      StartFreePlanUseCase startFreePlan,
      RecordAuditEventUseCase audit) {
    return new DefaultCreateOrganizationUseCase(
        provisioning, requests, organizations, memberships, startFreePlan, audit);
  }
}

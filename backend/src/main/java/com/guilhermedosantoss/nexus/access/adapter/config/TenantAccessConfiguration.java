package com.guilhermedosantoss.nexus.access.adapter.config;

import com.guilhermedosantoss.nexus.access.application.usecase.DefaultIntegrationAccessResolver;
import com.guilhermedosantoss.nexus.access.application.usecase.DefaultPermissionGuard;
import com.guilhermedosantoss.nexus.access.application.usecase.DefaultSystemTenantAccess;
import com.guilhermedosantoss.nexus.access.application.usecase.DefaultTenantAccessResolver;
import com.guilhermedosantoss.nexus.access.application.usecase.DefaultTenantJoining;
import com.guilhermedosantoss.nexus.access.application.usecase.DefaultTenantProvisioning;
import com.guilhermedosantoss.nexus.access.domain.authorization.RolePermissionMatrix;
import com.guilhermedosantoss.nexus.organizations.application.usecase.FindActiveMembershipUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.FindInvitationByTokenHashUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.FindServicePrincipalLinkUseCase;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.IntegrationAccessResolver;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.application.usecase.SystemTenantAccess;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantAccessResolver;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantJoining;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantProvisioning;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Monta as decisões deste módulo por trás dos contratos do núcleo compartilhado: o resolvedor de
 * acesso à organização ({@code ISO-06}), sobre a consulta de membership que {@code organizations}
 * publica; o equivalente dele para integrações ({@code IAM-05}), sobre os vínculos de service
 * principal do mesmo módulo; e a guarda de permissões ({@code ACC-01}), sobre a matriz padrão.
 *
 * <p>Os outros módulos só dependem dos contratos compartilhados montados aqui ({@link
 * TenantAccessResolver}, {@link IntegrationAccessResolver}, {@link PermissionGuard}, {@link
 * TenantProvisioning}, {@link TenantJoining} e {@link SystemTenantAccess}); nenhum deles importa
 * este módulo. A borda HTTP do resolvedor é registrada por {@code TenantAccessWebConfiguration}.
 */
@Configuration(proxyBeanMethods = false)
class TenantAccessConfiguration {

  @Bean
  TenantAccessResolver tenantAccessResolver(FindActiveMembershipUseCase findActiveMembership) {
    return new DefaultTenantAccessResolver(findActiveMembership);
  }

  /**
   * O equivalente para máquinas: requisições de integração resolvidas pelos vínculos de service
   * principal.
   */
  @Bean
  IntegrationAccessResolver integrationAccessResolver(FindServicePrincipalLinkUseCase findLink) {
    return new DefaultIntegrationAccessResolver(findLink);
  }

  /**
   * O único produtor de um contexto de tenant sem membership: uma transação para uma organização
   * recém-gerada, usada na criação de organizações (ORG-02).
   */
  @Bean
  TenantProvisioning tenantProvisioning(TenantTransactionRunner transactions) {
    return new DefaultTenantProvisioning(transactions);
  }

  /**
   * O único produtor de um contexto de tenant para quem ainda não é membro: uma transação na
   * organização do convite cujo hash de token é dado (ACC-04).
   */
  @Bean
  TenantJoining tenantJoining(
      FindInvitationByTokenHashUseCase findInvitation, TenantTransactionRunner transactions) {
    return new DefaultTenantJoining(findInvitation, transactions);
  }

  /** O contexto das rotinas da própria plataforma, sem ninguém por trás (PAY-06). */
  @Bean
  SystemTenantAccess systemTenantAccess() {
    return new DefaultSystemTenantAccess();
  }

  @Bean
  PermissionGuard permissionGuard() {
    return new DefaultPermissionGuard(RolePermissionMatrix.standard());
  }
}

package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.OrganizationDetails;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.organization.Organization;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantNotFoundException;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import java.util.Objects;

/**
 * O {@link GetOrganizationUseCase} padrão: a matriz de permissões e depois uma transação de tenant
 * só de leitura, que lê a organização do contexto. O Row-Level Security limita a leitura a essa
 * organização; o papel da resposta é o resolvido para esta requisição.
 */
public final class DefaultGetOrganizationUseCase implements GetOrganizationUseCase {

  private final PermissionGuard guard;
  private final TenantTransactionRunner transactions;
  private final OrganizationRepository organizations;

  public DefaultGetOrganizationUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      OrganizationRepository organizations) {
    this.guard = Objects.requireNonNull(guard, "guard");
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.organizations = Objects.requireNonNull(organizations, "organizations");
  }

  @Override
  public OrganizationDetails execute(TenantAccess access) {
    Objects.requireNonNull(access, "access");
    guard.require(access, Permission.ORGANIZATION_READ, ResourceFacts.none());
    Organization organization =
        transactions.read(
            access.context(),
            () ->
                organizations
                    .findById(access.context().tenantId())
                    // O resolvedor encontrou a organização há um instante, e organizações nunca são
                    // apagadas; não a encontrar aqui significa que ela não está à vista desta
                    // transação.
                    .orElseThrow(TenantNotFoundException::new));
    return OrganizationViews.details(organization, organization.version(), access.role());
  }
}

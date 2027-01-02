package com.guilhermedosantoss.nexus.organizations.application.port;

import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationStatus;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Optional;

/**
 * Lê a situação de uma organização e a segura até a transação terminar ({@code ACC-04}): um lock
 * compartilhado da linha ({@code FOR SHARE}), para uma suspensão confirmada ao mesmo tempo esperar
 * pela operação que leu a organização como ativa, e para a operação nunca agir sobre uma situação
 * que mudou por baixo dela. É pego por último, depois das memberships e dos convites, na ordem de
 * locks aprovada.
 */
public interface OrganizationStatusLock {

  /** A situação da organização da transação de tenant atual, com lock compartilhado. */
  Optional<OrganizationStatus> lockStatus(TenantId tenantId);
}

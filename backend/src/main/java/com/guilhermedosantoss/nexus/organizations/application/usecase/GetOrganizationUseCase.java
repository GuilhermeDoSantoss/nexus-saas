package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.OrganizationDetails;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * Lê a organização para a qual o acesso foi resolvido ({@code ORG-03}), com o papel de quem chama e
 * a versão que uma mudança tem de nomear. É permitido a todo membro ({@code ORGANIZATION_READ}).
 */
public interface GetOrganizationUseCase extends UseCase<TenantAccess, OrganizationDetails> {}

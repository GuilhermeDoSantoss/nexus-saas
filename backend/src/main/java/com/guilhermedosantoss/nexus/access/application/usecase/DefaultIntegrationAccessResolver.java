package com.guilhermedosantoss.nexus.access.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.ServicePrincipalLink;
import com.guilhermedosantoss.nexus.organizations.application.dto.ServicePrincipalLinkQuery;
import com.guilhermedosantoss.nexus.organizations.application.usecase.FindServicePrincipalLinkUseCase;
import com.guilhermedosantoss.nexus.shared.application.dto.IntegrationAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.ServicePrincipal;
import com.guilhermedosantoss.nexus.shared.application.usecase.IntegrationAccessResolver;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantNotFoundException;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantSuspendedException;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Objects;

/**
 * O resolvedor de acesso da integração ({@code IAM-05}): o único lugar que transforma a organização
 * de uma requisição de integração num {@link IntegrationAccess}.
 *
 * <p>A ordem, em que cada passo tem de passar: pergunta-se ao repositório de vínculos, neste
 * momento, por um vínculo ativo do principal com a organização pedida (nenhum: {@link
 * TenantNotFoundException}, seja qual for o motivo); a organização tem de estar ativa (suspensa:
 * {@link TenantSuspendedException}). Só então o acesso é construído, sem papel e sem pessoa.
 *
 * <p>Ele lê o vínculo pelo caso de uso que {@code organizations} publica, o módulo dono de
 * organizações, memberships e vínculos, exatamente como o resolvedor de pessoas lê as memberships.
 * Não guarda estado e pode ser usado por várias threads: nem cache, nem valor preso à thread.
 */
public final class DefaultIntegrationAccessResolver implements IntegrationAccessResolver {

  private final FindServicePrincipalLinkUseCase findLink;

  public DefaultIntegrationAccessResolver(FindServicePrincipalLinkUseCase findLink) {
    this.findLink = Objects.requireNonNull(findLink, "findLink");
  }

  @Override
  public IntegrationAccess resolve(ServicePrincipal principal, TenantId requestedTenant) {
    Objects.requireNonNull(principal, "principal");
    Objects.requireNonNull(requestedTenant, "requestedTenant");
    ServicePrincipalLink link =
        findLink
            .execute(new ServicePrincipalLinkQuery(principal, requestedTenant))
            .orElseThrow(TenantNotFoundException::new);
    if (link.organizationSuspended()) {
      throw new TenantSuspendedException();
    }
    return new IntegrationAccess(requestedTenant, principal);
  }
}

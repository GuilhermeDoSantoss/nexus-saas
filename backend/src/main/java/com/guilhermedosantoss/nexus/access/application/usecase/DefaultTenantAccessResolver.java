package com.guilhermedosantoss.nexus.access.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.ActiveMembership;
import com.guilhermedosantoss.nexus.organizations.application.dto.ActiveMembershipQuery;
import com.guilhermedosantoss.nexus.organizations.application.usecase.FindActiveMembershipUseCase;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantAccessResolver;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantNotFoundException;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantSuspendedException;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Objects;

/**
 * O resolvedor de acesso à organização ({@code ISO-06}): o único lugar que transforma uma
 * organização pedida num {@link TenantContext}.
 *
 * <p>A ordem das conferências, em que cada uma tem de passar:
 *
 * <ol>
 *   <li>Pergunta-se ao repositório de memberships, neste momento, por uma membership ativa do
 *       principal na organização pedida. Nenhuma: {@link TenantNotFoundException}, seja qual for o
 *       motivo.
 *   <li>A membership tem de ser da identidade da sessão. O emissor e o subject levam a uma
 *       identidade só, e ela é imutável, então uma diferença significa que a sessão e o banco
 *       discordam (por exemplo, uma sessão mais antiga do que um banco restaurado). Nenhum acesso é
 *       concedido; a falha é comunicada como erro inesperado, porque escondê-la como "não
 *       encontrada" esconderia também a inconsistência.
 *   <li>A organização tem de estar ativa. Suspensa: {@link TenantSuspendedException}.
 * </ol>
 *
 * <p>Só então o contexto é construído: a organização pedida, a identidade da sessão e o papel
 * gravado na membership. Uma falha do banco segue sem mudança e nunca produz um contexto.
 *
 * <p>Por que ele lê a membership pelo caso de uso de {@code organizations}, e não por uma porta
 * própria: esse caso de uso já é a fronteira publicada, e substituível em teste, do módulo dono dos
 * dados. Uma porta neste módulo só repassaria a chamada.
 *
 * <p>Não guarda estado e pode ser usado por várias threads. Nada fica entre chamadas: nem cache,
 * nem valor preso à thread.
 */
public final class DefaultTenantAccessResolver implements TenantAccessResolver {

  private final FindActiveMembershipUseCase findActiveMembership;

  public DefaultTenantAccessResolver(FindActiveMembershipUseCase findActiveMembership) {
    this.findActiveMembership =
        Objects.requireNonNull(findActiveMembership, "findActiveMembership");
  }

  /**
   * @throws IllegalStateException se a identidade gravada do principal for diferente da identidade
   *     da sessão
   */
  @Override
  public TenantAccess resolve(AuthenticatedIdentity identity, TenantId requestedTenant) {
    Objects.requireNonNull(identity, "identity");
    Objects.requireNonNull(requestedTenant, "requestedTenant");

    ActiveMembership membership =
        findActiveMembership
            .execute(
                new ActiveMembershipQuery(identity.issuer(), identity.subject(), requestedTenant))
            .orElseThrow(TenantNotFoundException::new);

    if (!membership.identityId().equals(identity.identityId())) {
      throw new IllegalStateException("Stored identity of the principal differs from the session");
    }
    if (membership.organizationSuspended()) {
      throw new TenantSuspendedException();
    }
    return new TenantAccess(
        new TenantContext(requestedTenant, identity.identityId()), membership.role());
  }
}

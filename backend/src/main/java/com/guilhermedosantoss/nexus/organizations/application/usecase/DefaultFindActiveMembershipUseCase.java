package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.ActiveMembership;
import com.guilhermedosantoss.nexus.organizations.application.dto.ActiveMembershipQuery;
import com.guilhermedosantoss.nexus.organizations.application.port.ActiveMembershipLookup;
import java.util.Objects;
import java.util.Optional;

/**
 * O {@link FindActiveMembershipUseCase} padrão.
 *
 * <p>Além de delegar à consulta, recusa uma resposta sobre uma organização que não é a perguntada.
 * A consulta filtra por organização; se esse filtro um dia se perdesse, a resposta da organização
 * errada tem de falhar às claras, em vez de virar um contexto para ela.
 */
public final class DefaultFindActiveMembershipUseCase implements FindActiveMembershipUseCase {

  private final ActiveMembershipLookup lookup;

  public DefaultFindActiveMembershipUseCase(ActiveMembershipLookup lookup) {
    this.lookup = Objects.requireNonNull(lookup, "lookup");
  }

  /**
   * @throws IllegalStateException se a consulta responde sobre outra organização
   */
  @Override
  public Optional<ActiveMembership> execute(ActiveMembershipQuery query) {
    Objects.requireNonNull(query, "query");
    Optional<ActiveMembership> membership = lookup.find(query);
    membership.ifPresent(found -> {
      if (!found.tenantId().equals(query.tenantId())) {
        throw new IllegalStateException("Membership lookup answered for another organization");
      }
    });
    return membership;
  }
}

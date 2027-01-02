package com.guilhermedosantoss.nexus.organizations.application.port;

import com.guilhermedosantoss.nexus.organizations.application.dto.ActiveMembership;
import com.guilhermedosantoss.nexus.organizations.application.dto.ActiveMembershipQuery;
import java.util.Optional;

/**
 * Lê a membership ativa de um principal numa organização pela consulta restrita da ADR-013, fora de
 * qualquer transação de tenant.
 *
 * <p>As implementações têm de responder do banco a cada chamada (sem cache: uma revogação vale já
 * na próxima), ler a identidade e a membership num comando consistente e deixar seguir qualquer
 * falha do banco.
 */
public interface ActiveMembershipLookup {

  /**
   * @param query principal e organização
   * @return a membership ativa, ou vazio se não há nenhuma
   */
  Optional<ActiveMembership> find(ActiveMembershipQuery query);
}

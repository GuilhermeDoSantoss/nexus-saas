package com.guilhermedosantoss.nexus.access.domain.authorization;

import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;

/**
 * Uma condição do recurso que algumas células da matriz associam a uma permissão.
 *
 * <p>Cada condição lê um fato que o caso de uso conferiu. Um fato não informado não atende à
 * condição: uma pergunta incompleta é uma recusa, nunca uma concessão.
 */
enum Condition {

  /** O membro participa do projeto (nota N4 da matriz de acesso). */
  ASSIGNED_TO_PROJECT {
    @Override
    boolean isSatisfiedBy(ResourceFacts facts) {
      return facts.assignedToProject().orElse(false);
    }
  },

  /** O membro é o responsável pela tarefa (nota N5). */
  RESPONSIBLE_FOR_TASK {
    @Override
    boolean isSatisfiedBy(ResourceFacts facts) {
      return facts.responsibleForTask().orElse(false);
    }
  },

  /** O membro sobre quem se age não é OWNER (nota N2, decisão GOV-16). */
  TARGET_IS_NOT_OWNER {
    @Override
    boolean isSatisfiedBy(ResourceFacts facts) {
      return facts.targetRole().map(role -> role != TenantRole.OWNER).orElse(false);
    }
  },

  /**
   * O papel concedido não é OWNER: o limite de um ADMIN (notas N1 e N2, decisão GOV-16). Um OWNER
   * concede qualquer papel, inclusive OWNER (GOV-25, decisão C).
   */
  GRANTED_ROLE_IS_NOT_OWNER {
    @Override
    boolean isSatisfiedBy(ResourceFacts facts) {
      return facts.grantedRole().map(role -> role != TenantRole.OWNER).orElse(false);
    }
  };

  abstract boolean isSatisfiedBy(ResourceFacts facts);
}

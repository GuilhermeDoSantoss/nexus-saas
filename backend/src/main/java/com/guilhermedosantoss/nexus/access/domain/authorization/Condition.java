package com.guilhermedosantoss.nexus.access.domain.authorization;

import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;

/**
 * A condition on the resource that some cells of the matrix attach to a permission.
 *
 * <p>Each condition reads one fact the use case verified. A fact that was not stated does not
 * satisfy the condition: an incomplete question is a denial, never a grant.
 */
enum Condition {

  /** The member is assigned to the project (note N4 of the access matrix). */
  ASSIGNED_TO_PROJECT {
    @Override
    boolean isSatisfiedBy(ResourceFacts facts) {
      return facts.assignedToProject().orElse(false);
    }
  },

  /** The member is the person responsible for the task (note N5). */
  RESPONSIBLE_FOR_TASK {
    @Override
    boolean isSatisfiedBy(ResourceFacts facts) {
      return facts.responsibleForTask().orElse(false);
    }
  },

  /** The member acted upon is not an OWNER (note N2, decision GOV-16). */
  TARGET_IS_NOT_OWNER {
    @Override
    boolean isSatisfiedBy(ResourceFacts facts) {
      return facts.targetRole().map(role -> role != TenantRole.OWNER).orElse(false);
    }
  },

  /**
   * The role being granted is not OWNER (notes N1 and N2, decision GOV-16; for OWNER itself, until
   * the open question Q4 of GOV-05 is decided).
   */
  GRANTED_ROLE_IS_NOT_OWNER {
    @Override
    boolean isSatisfiedBy(ResourceFacts facts) {
      return facts.grantedRole().map(role -> role != TenantRole.OWNER).orElse(false);
    }
  };

  abstract boolean isSatisfiedBy(ResourceFacts facts);
}

package com.guilhermedosantoss.nexus.organizations.application.port;

import com.guilhermedosantoss.nexus.organizations.application.dto.ActiveMembership;
import com.guilhermedosantoss.nexus.organizations.application.dto.ActiveMembershipQuery;
import java.util.Optional;

/**
 * Reads the active membership of one principal in one organization through the restricted lookup of
 * ADR-013, outside any tenant transaction.
 *
 * <p>Implementations must answer from the database at every call (no cache: a revocation takes
 * effect on the next call), read the identity and the membership in one consistent statement, and
 * let any failure of the store propagate.
 */
public interface ActiveMembershipLookup {

  /**
   * @param query principal and organization
   * @return the active membership, or empty if there is none
   */
  Optional<ActiveMembership> find(ActiveMembershipQuery query);
}

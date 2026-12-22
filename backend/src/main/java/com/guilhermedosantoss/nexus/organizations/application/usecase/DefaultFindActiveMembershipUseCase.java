package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.ActiveMembership;
import com.guilhermedosantoss.nexus.organizations.application.dto.ActiveMembershipQuery;
import com.guilhermedosantoss.nexus.organizations.application.port.ActiveMembershipLookup;
import java.util.Objects;
import java.util.Optional;

/**
 * Default {@link FindActiveMembershipUseCase}.
 *
 * <p>Besides delegating to the lookup, it refuses an answer about another organization than the one
 * asked for. The lookup filters by organization; should that filter ever be lost, the answer for
 * the wrong tenant must fail loudly instead of becoming a context for it.
 */
public final class DefaultFindActiveMembershipUseCase implements FindActiveMembershipUseCase {

  private final ActiveMembershipLookup lookup;

  public DefaultFindActiveMembershipUseCase(ActiveMembershipLookup lookup) {
    this.lookup = Objects.requireNonNull(lookup, "lookup");
  }

  /**
   * @throws IllegalStateException if the lookup answers for another organization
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

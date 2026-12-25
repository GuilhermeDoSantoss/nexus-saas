package com.guilhermedosantoss.nexus.shared.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Collection;
import java.util.Map;

/**
 * The current display names of members of an organization, for modules that show who did something
 * without owning identities (AUD-03, decision D5). {@code organizations} implements it; the
 * contract lives in {@code shared} because {@code organizations} already depends on {@code audit}
 * to record its events, and the reverse dependency would form a cycle.
 *
 * <p>Answers in one batch for a whole page, never one call per row. Only active members with a name
 * are answered; anyone else (a member who left, an identity that never set a name) is simply absent
 * from the result, and the caller shows its identifier instead. These are names as they are now,
 * not as they were when something happened: no historical name is kept anywhere.
 *
 * <p>Must run inside the caller's tenant transaction of {@code tenantId}.
 */
public interface MemberDisplayNames {

  /**
   * @param tenantId the organization of the current transaction
   * @param identities the identities to name; duplicates are harmless
   * @return the names found, by identity; never {@code null}
   */
  Map<IdentityId, String> currentNamesOf(TenantId tenantId, Collection<IdentityId> identities);
}

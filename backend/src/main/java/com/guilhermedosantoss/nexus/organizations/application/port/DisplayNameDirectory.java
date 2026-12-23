package com.guilhermedosantoss.nexus.organizations.application.port;

import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Collection;
import java.util.Map;

/**
 * Display names of the people of one organization ({@code GOV-27}), read for a page of members at
 * once.
 *
 * <p>Contract: call inside the tenant transaction of {@code tenantId}. Only identities that are
 * active members of that organization have an entry; an identity of another organization, a removed
 * member or a person without a name has none. One call per page, never one per person. The names
 * are for display only and never decide anything.
 */
public interface DisplayNameDirectory {

  /**
   * The display names of those of {@code identities} that are active members of the organization of
   * the current transaction and have a name.
   */
  Map<IdentityId, String> namesOf(TenantId tenantId, Collection<IdentityId> identities);
}

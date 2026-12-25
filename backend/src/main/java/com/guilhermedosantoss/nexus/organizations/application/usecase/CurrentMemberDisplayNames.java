package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.port.DisplayNameDirectory;
import com.guilhermedosantoss.nexus.shared.application.usecase.MemberDisplayNames;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Collection;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * {@link MemberDisplayNames} for other modules, over the same restricted directory the member and
 * collaborator lists use ({@code GOV-27}): one call for the whole batch, answering only for active
 * members of the organization of the transaction, never an e-mail. Duplicates are removed before
 * the lookup, so a page where one person did twenty things asks for that person once.
 */
public final class CurrentMemberDisplayNames implements MemberDisplayNames {

  private final DisplayNameDirectory directory;

  public CurrentMemberDisplayNames(DisplayNameDirectory directory) {
    this.directory = Objects.requireNonNull(directory, "directory");
  }

  @Override
  public Map<IdentityId, String> currentNamesOf(
      TenantId tenantId, Collection<IdentityId> identities) {
    Objects.requireNonNull(tenantId, "tenantId");
    Objects.requireNonNull(identities, "identities");
    return directory.namesOf(tenantId, Set.copyOf(identities));
  }
}

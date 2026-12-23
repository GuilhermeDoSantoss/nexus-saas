package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.CollaboratorPage;
import com.guilhermedosantoss.nexus.organizations.application.dto.ListCollaboratorsQuery;
import com.guilhermedosantoss.nexus.organizations.application.port.DisplayNameDirectory;
import com.guilhermedosantoss.nexus.organizations.application.port.MemberDirectory;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Default {@link ListCollaboratorsUseCase}: the permission matrix first, then one read-only tenant
 * transaction over the identities of the active members only. The directory method it calls returns
 * identifiers and nothing else, so no administrative fact can reach this view.
 */
public final class DefaultListCollaboratorsUseCase implements ListCollaboratorsUseCase {

  private final PermissionGuard guard;
  private final TenantTransactionRunner transactions;
  private final MemberDirectory directory;
  private final DisplayNameDirectory displayNames;

  public DefaultListCollaboratorsUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      MemberDirectory directory,
      DisplayNameDirectory displayNames) {
    this.guard = Objects.requireNonNull(guard, "guard");
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.directory = Objects.requireNonNull(directory, "directory");
    this.displayNames = Objects.requireNonNull(displayNames, "displayNames");
  }

  @Override
  public CollaboratorPage execute(ListCollaboratorsQuery query) {
    Objects.requireNonNull(query, "query");
    TenantAccess access = query.access();
    guard.require(access, Permission.MEMBER_LIST_COLLABORATORS, ResourceFacts.none());
    int size = query.page().size();
    // The page and the names of its people are read in the same transaction of the organization:
    // one statement for the page, one for its names (GOV-27), never one per person.
    return transactions.read(
        access.context(),
        () -> {
          List<IdentityId> rows =
              directory.activeMembers(access.context().tenantId(), query.page().after(), size + 1);
          List<IdentityId> page = rows.size() <= size ? rows : rows.subList(0, size);
          Optional<IdentityId> next =
              rows.size() <= size ? Optional.empty() : Optional.of(page.get(size - 1));
          return new CollaboratorPage(
              page, displayNames.namesOf(access.context().tenantId(), page), next);
        });
  }
}

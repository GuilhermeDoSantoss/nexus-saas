package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.CollaboratorPage;
import com.guilhermedosantoss.nexus.organizations.application.dto.ListCollaboratorsQuery;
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

  public DefaultListCollaboratorsUseCase(
      PermissionGuard guard, TenantTransactionRunner transactions, MemberDirectory directory) {
    this.guard = Objects.requireNonNull(guard, "guard");
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.directory = Objects.requireNonNull(directory, "directory");
  }

  @Override
  public CollaboratorPage execute(ListCollaboratorsQuery query) {
    Objects.requireNonNull(query, "query");
    TenantAccess access = query.access();
    guard.require(access, Permission.MEMBER_LIST_COLLABORATORS, ResourceFacts.none());
    List<IdentityId> rows =
        transactions.read(
            access.context(),
            () ->
                directory.activeMembers(
                    access.context().tenantId(), query.page().after(), query.page().size() + 1));
    int size = query.page().size();
    if (rows.size() <= size) {
      return new CollaboratorPage(rows, Optional.empty());
    }
    List<IdentityId> page = rows.subList(0, size);
    return new CollaboratorPage(page, Optional.of(page.get(size - 1)));
  }
}

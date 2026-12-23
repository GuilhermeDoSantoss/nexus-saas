package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.ListMembersQuery;
import com.guilhermedosantoss.nexus.organizations.application.dto.MemberPage;
import com.guilhermedosantoss.nexus.organizations.application.dto.MemberSummary;
import com.guilhermedosantoss.nexus.organizations.application.port.MemberDirectory;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Default {@link ListMembersUseCase}: the permission matrix first, then one read-only tenant
 * transaction that reads one row more than the page holds, to know whether another page follows
 * without counting the whole list.
 */
public final class DefaultListMembersUseCase implements ListMembersUseCase {

  private final PermissionGuard guard;
  private final TenantTransactionRunner transactions;
  private final MemberDirectory directory;

  public DefaultListMembersUseCase(
      PermissionGuard guard, TenantTransactionRunner transactions, MemberDirectory directory) {
    this.guard = Objects.requireNonNull(guard, "guard");
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.directory = Objects.requireNonNull(directory, "directory");
  }

  @Override
  public MemberPage execute(ListMembersQuery query) {
    Objects.requireNonNull(query, "query");
    TenantAccess access = query.access();
    guard.require(access, Permission.MEMBER_LIST, ResourceFacts.none());
    List<MemberSummary> rows =
        transactions.read(
            access.context(),
            () ->
                directory.members(
                    access.context().tenantId(),
                    query.status(),
                    query.page().after(),
                    query.page().size() + 1));
    int size = query.page().size();
    if (rows.size() <= size) {
      return new MemberPage(rows, Optional.empty());
    }
    List<MemberSummary> page = rows.subList(0, size);
    return new MemberPage(page, Optional.of(page.get(size - 1).identityId()));
  }
}

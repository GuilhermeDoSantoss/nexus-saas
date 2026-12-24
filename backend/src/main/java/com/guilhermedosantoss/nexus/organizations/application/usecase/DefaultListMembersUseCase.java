package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.ListMembersQuery;
import com.guilhermedosantoss.nexus.organizations.application.dto.MemberPage;
import com.guilhermedosantoss.nexus.organizations.application.dto.MemberSummary;
import com.guilhermedosantoss.nexus.organizations.application.port.DisplayNameDirectory;
import com.guilhermedosantoss.nexus.organizations.application.port.MemberDirectory;
import com.guilhermedosantoss.nexus.shared.application.dto.KeysetSlice;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import java.util.Objects;

/**
 * Default {@link ListMembersUseCase}: the permission matrix first, then one read-only tenant
 * transaction that reads one row more than the page holds, to know whether another page follows
 * without counting the whole list.
 */
public final class DefaultListMembersUseCase implements ListMembersUseCase {

  private final PermissionGuard guard;
  private final TenantTransactionRunner transactions;
  private final MemberDirectory directory;
  private final DisplayNameDirectory displayNames;

  public DefaultListMembersUseCase(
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
  public MemberPage execute(ListMembersQuery query) {
    Objects.requireNonNull(query, "query");
    TenantAccess access = query.access();
    guard.require(access, Permission.MEMBER_LIST, ResourceFacts.none());
    // The page and the names of its people are read in the same transaction of the organization:
    // one statement for the page, one for its names (GOV-27), never one per person.
    return transactions.read(
        access.context(),
        () -> {
          KeysetSlice<MemberSummary> slice =
              KeysetSlice.of(
                  directory.members(
                      access.context().tenantId(),
                      query.status(),
                      query.page().after(),
                      query.page().rowsToRead()),
                  query.page());
          return new MemberPage(
              slice.items(),
              displayNames.namesOf(
                  access.context().tenantId(),
                  slice.items().stream().map(MemberSummary::identityId).toList()),
              slice.continueAfter(MemberSummary::identityId));
        });
  }
}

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
 * O {@link ListMembersUseCase} padrão: antes a matriz de permissões, depois uma transação de tenant
 * só de leitura, que lê uma linha a mais do que cabe na página, para saber se há outra página sem
 * contar a lista inteira.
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
    // A página e os nomes das pessoas dela são lidos na mesma transação da organização: um comando
    // para a página, um para os nomes (GOV-27), nunca um por pessoa.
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

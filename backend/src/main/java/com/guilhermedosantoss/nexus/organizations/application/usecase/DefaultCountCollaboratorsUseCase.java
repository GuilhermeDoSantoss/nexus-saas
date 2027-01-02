package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.port.MemberDirectory;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import java.util.Objects;
import java.util.OptionalLong;

/**
 * O {@link CountCollaboratorsUseCase} padrão: antes a matriz de permissões, para um papel que não
 * pode ver os colaboradores não custar comando nenhum; depois uma contagem, numa transação de
 * tenant só de leitura.
 */
public final class DefaultCountCollaboratorsUseCase implements CountCollaboratorsUseCase {

  private final PermissionGuard guard;
  private final TenantTransactionRunner transactions;
  private final MemberDirectory directory;

  public DefaultCountCollaboratorsUseCase(
      PermissionGuard guard, TenantTransactionRunner transactions, MemberDirectory directory) {
    this.guard = Objects.requireNonNull(guard, "guard");
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.directory = Objects.requireNonNull(directory, "directory");
  }

  @Override
  public OptionalLong execute(TenantAccess access) {
    Objects.requireNonNull(access, "access");
    if (!guard
        .decide(access, Permission.MEMBER_LIST_COLLABORATORS, ResourceFacts.none())
        .allowed()) {
      return OptionalLong.empty();
    }
    return OptionalLong.of(
        transactions.read(
            access.context(), () -> directory.countActiveMembers(access.context().tenantId())));
  }
}

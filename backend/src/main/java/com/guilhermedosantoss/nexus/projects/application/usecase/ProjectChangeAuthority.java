package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMembershipRoleUseCase;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionDeniedException;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantNotFoundException;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.util.Objects;
import java.util.Optional;

/**
 * A nova conferência que toda mudança de um projeto existente faz dentro da transação dela (PRJ-03,
 * PRJ-04): a membership de quem chama é travada e lida de novo ({@code FOR SHARE}, por {@code
 * organizations}), e a matriz de permissões decide com o papel que ela tem agora e a participação
 * lida sob o lock do projeto.
 *
 * <p><b>A leitura vem primeiro.</b> Um projeto que quem chama não pode ler responde como ausente
 * ({@code 404 project.not_found}), mesmo para um papel que poderia mudá-lo se participasse: a
 * resposta nunca confirma que um projeto escondido existe. Só quem o lê fica sabendo que não pode
 * mudá-lo ({@code 403}). Uma membership revogada durante a requisição responde {@code 404
 * tenant.not_found}. Até a transação terminar, nem o papel nem a participação podem mudar.
 *
 * <p>É chamada depois de a linha do projeto ser travada, então a ordem de locks da ADR-006 ({@code
 * projects} antes de {@code memberships}) se mantém.
 */
final class ProjectChangeAuthority {

  private final PermissionGuard guard;
  private final LockMembershipRoleUseCase membershipRole;

  ProjectChangeAuthority(PermissionGuard guard, LockMembershipRoleUseCase membershipRole) {
    this.guard = Objects.requireNonNull(guard, "guard");
    this.membershipRole = Objects.requireNonNull(membershipRole, "membershipRole");
  }

  /**
   * Só segue se quem chama ainda lê o projeto e ainda pode exercer {@code change} sobre ele.
   *
   * @param assigned se quem chama participa do projeto, lido sob o lock do projeto
   */
  void requireStillAllowed(TenantContext context, boolean assigned, Permission change) {
    requireAllowed(membershipRole.execute(context), assigned, change);
  }

  /**
   * A mesma decisão com um papel que quem chama já travou, para uma mudança que trava mais do que a
   * membership dele num comando só (PRJ-05).
   *
   * @param lockedRole o papel de quem chama, como travado; vazio quando a membership dele foi
   *     revogada ou não existe mais
   */
  void requireAllowed(Optional<TenantRole> lockedRole, boolean assigned, Permission change) {
    TenantRole role = lockedRole.orElseThrow(TenantNotFoundException::new);
    ResourceFacts facts = ResourceFacts.project(assigned);
    if (!guard.decideForRole(role, Permission.PROJECT_READ, facts).allowed()) {
      throw new ProjectNotFoundException();
    }
    if (!guard.decideForRole(role, change, facts).allowed()) {
      throw new PermissionDeniedException();
    }
  }
}

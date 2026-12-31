package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecord;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.organizations.application.dto.LockedMemberPair;
import com.guilhermedosantoss.nexus.organizations.application.dto.MemberPairQuery;
import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMemberPairUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMembershipRoleUseCase;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectMemberCommand;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectRevisions;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectRevisions.LockedProject;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.util.Objects;

/**
 * O que atribuir e desatribuir um participante de projeto têm em comum (PRJ-05): a recusa antes de
 * qualquer transação, os locks e as novas verificações dentro dela, e o registro de auditoria.
 *
 * <p><b>Dentro da transação, na ordem global de locks do ADR-006</b> ({@code projects}, depois
 * {@code memberships}, depois as escritas em {@code tasks} e {@code project_members}; uma remoção
 * escreve as tarefas primeiro porque a foreign key exige, a exceção que o ADR-006 registra):
 *
 * <ol>
 *   <li>a linha do projeto, {@code FOR UPDATE}, com a participação de quem chama: toda mudança dos
 *       participantes de um projeto é serializada nela, então dois administradores nunca se
 *       intercalam;
 *   <li>as memberships de quem chama e do alvo juntas, {@code FOR SHARE}, na ordem da identidade:
 *       nenhuma das duas pode ser revogada ou mudar de papel até o commit, e uma remoção da
 *       organização já em andamento é esperada e tem o resultado lido;
 *   <li>a matriz de permissões de novo, com o papel travado: quem não lê mais o projeto recebe
 *       {@code 404}, quem o lê mas não gerencia os participantes recebe {@code 403}, quem teve a
 *       membership encerrada recebe {@code 404 tenant.not_found};
 *   <li>um projeto arquivado recusa ({@code 409}).
 * </ol>
 *
 * <p>Só então quem chama pode escrever em {@code project_members}. Uma membership encerrada ao
 * mesmo tempo, portanto, nunca mantém uma participação: ou a remoção confirma primeiro e o alvo não
 * está mais ativo aqui, ou esta transação confirma primeiro e a remoção, que espera pelo lock
 * compartilhado, apaga o que acabou de ser gravado.
 */
final class ProjectMemberAdministration {

  private final PermissionGuard guard;
  private final ProjectRevisions revisions;
  private final LockMemberPairUseCase memberPair;
  private final ProjectChangeAuthority authority;
  private final RecordAuditEventUseCase audit;

  ProjectMemberAdministration(
      PermissionGuard guard,
      ProjectRevisions revisions,
      LockMemberPairUseCase memberPair,
      LockMembershipRoleUseCase membershipRole,
      RecordAuditEventUseCase audit) {
    this.guard = Objects.requireNonNull(guard, "guard");
    this.revisions = Objects.requireNonNull(revisions, "revisions");
    this.memberPair = Objects.requireNonNull(memberPair, "memberPair");
    this.authority = new ProjectChangeAuthority(guard, membershipRole);
    this.audit = Objects.requireNonNull(audit, "audit");
  }

  /**
   * Antes de qualquer conexão: MEMBER e VIEWER não gerenciam participantes de projeto nenhum,
   * atribuídos ou não; a recusa é {@code 403}, a mesma resposta para qualquer identificador.
   */
  void requireRoleMayEverManage(ProjectMemberCommand command) {
    guard.require(command.access(), Permission.PROJECT_MANAGE_MEMBERS, ResourceFacts.project(true));
  }

  /**
   * Os passos 1 a 4 acima. Precisa rodar dentro da transação de leitura e escrita do comando, no
   * tenant.
   *
   * @return se o alvo tem uma membership ativa agora (travada até o commit)
   */
  boolean lockAndRecheck(ProjectMemberCommand command) {
    TenantContext context = command.access().context();
    LockedProject locked =
        revisions
            .lockForChange(context.tenantId(), command.projectId(), context.identityId())
            .orElseThrow(ProjectNotFoundException::new);
    LockedMemberPair roles = memberPair.execute(new MemberPairQuery(context, command.member()));
    authority.requireAllowed(
        roles.caller(), locked.changerAssigned(), Permission.PROJECT_MANAGE_MEMBERS);
    locked.project().requireActive();
    return roles.other().isPresent();
  }

  void record(TenantContext context, AuditAction action, ProjectId project, IdentityId member) {
    audit.execute(new AuditRecord(context, action, AssignmentIdentifier.of(project, member)));
  }
}

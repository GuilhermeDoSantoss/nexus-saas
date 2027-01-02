package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecord;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.ReserveProjectSlotUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMembershipRoleUseCase;
import com.guilhermedosantoss.nexus.projects.application.dto.CreateProjectCommand;
import com.guilhermedosantoss.nexus.projects.application.dto.CreatedProject;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectRepository;
import com.guilhermedosantoss.nexus.projects.domain.project.Project;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectDescription;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectName;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionDeniedException;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantNotFoundException;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.util.Objects;
import java.util.Optional;

/**
 * O {@link CreateProjectUseCase} padrão.
 *
 * <p><b>A ordem, e o motivo dela.</b>
 *
 * <ol>
 *   <li>Antes de qualquer conexão: a matriz de permissões para o papel com que a requisição foi
 *       resolvida e as regras do nome e da descrição. Um MEMBER, um VIEWER ou uma entrada inválida
 *       nunca chegam ao banco.
 *   <li>Numa transação de tenant de escrita:
 *       <ol>
 *         <li>Pega uma vaga da quota ({@code entitlements}): o contador de uso é travado para
 *             atualização, o plano em vigor decide o limite, e o contador avança, ou a criação é
 *             recusada com {@code 409}.
 *         <li>Trava a membership de quem chama contra mudança ({@code organizations}) e decide de
 *             novo com o papel que ele tem agora: um membro revogado ou rebaixado com a requisição
 *             em andamento não cria nada ({@code 404} ou {@code 403}) e não pode ser mudado até
 *             esta transação terminar, então a decisão vale na confirmação.
 *         <li>Insere o projeto e coloca nele quem o criou (FR-PRJ-02: um MANAGER mantém o acesso ao
 *             projeto que criou; é o que PRJ-02 lê).
 *         <li>Registra {@code project.created}, por último. O evento nomeia o projeto, nunca o nome
 *             ou o texto dele.
 *       </ol>
 * </ol>
 *
 * <p><b>Locks.</b> Em linhas que já existem: o contador de uso da organização e depois a membership
 * de quem chama, a ordem da ADR-006 ({@code usage} antes de {@code memberships}). As linhas do
 * projeto e da participação são novas, então nenhuma outra transação pode estar esperando por elas.
 * A administração de membros trava memberships e nunca o contador de uso, então as duas não podem
 * esperar uma pela outra em ciclo.
 *
 * <p><b>Atomicidade.</b> Qualquer falha depois de a vaga ser ocupada (a nova conferência do papel,
 * a inserção, a participação, a auditoria) desfaz a transação inteira, o contador incluído: não há
 * reserva a devolver, e nenhuma pode ficar para trás.
 */
public final class DefaultCreateProjectUseCase implements CreateProjectUseCase {

  private final PermissionGuard guard;
  private final TenantTransactionRunner transactions;
  private final ReserveProjectSlotUseCase quota;
  private final LockMembershipRoleUseCase membershipRole;
  private final ProjectRepository projects;
  private final RecordAuditEventUseCase audit;

  public DefaultCreateProjectUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      ReserveProjectSlotUseCase quota,
      LockMembershipRoleUseCase membershipRole,
      ProjectRepository projects,
      RecordAuditEventUseCase audit) {
    this.guard = Objects.requireNonNull(guard, "guard");
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.quota = Objects.requireNonNull(quota, "quota");
    this.membershipRole = Objects.requireNonNull(membershipRole, "membershipRole");
    this.projects = Objects.requireNonNull(projects, "projects");
    this.audit = Objects.requireNonNull(audit, "audit");
  }

  @Override
  public CreatedProject execute(CreateProjectCommand command) {
    Objects.requireNonNull(command, "command");
    TenantAccess access = command.access();
    guard.require(access, Permission.PROJECT_CREATE, ResourceFacts.none());
    ProjectName name = ProjectName.of(command.name());
    Optional<ProjectDescription> description = ProjectDescription.of(command.description());
    TenantContext context = access.context();
    return transactions.execute(
        context,
        () -> {
          quota.execute(context);
          requireStillAllowed(context);
          Project project =
              Project.create(
                  context.tenantId(),
                  ProjectId.generate(),
                  name,
                  description,
                  context.identityId());
          ProjectRepository.Stored stored = projects.add(project);
          projects.assignMember(context.tenantId(), project.id(), context.identityId());
          audit.execute(
              new AuditRecord(context, AuditAction.PROJECT_CREATED, project.id().toString()));
          return new CreatedProject(
              project.id(),
              project.name().value(),
              project.description().map(ProjectDescription::value),
              stored.status(),
              stored.version(),
              stored.createdAt());
        });
  }

  // O papel que quem chama tem agora, sob um lock que dura até a confirmação, perguntado de novo à
  // matriz.
  private void requireStillAllowed(TenantContext context) {
    TenantRole role = membershipRole.execute(context).orElseThrow(TenantNotFoundException::new);
    if (!guard.decideForRole(role, Permission.PROJECT_CREATE, ResourceFacts.none()).allowed()) {
      throw new PermissionDeniedException();
    }
  }
}

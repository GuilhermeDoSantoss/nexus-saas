package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecord;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.organizations.application.dto.LockedMemberPair;
import com.guilhermedosantoss.nexus.organizations.application.dto.MemberPairQuery;
import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMemberPairUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMembershipRoleUseCase;
import com.guilhermedosantoss.nexus.projects.application.dto.CreateTaskCommand;
import com.guilhermedosantoss.nexus.projects.application.dto.TaskDetails;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectAssignments;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectRevisions;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectRevisions.LockedProject;
import com.guilhermedosantoss.nexus.projects.application.port.TaskStore;
import com.guilhermedosantoss.nexus.projects.application.port.TaskStore.StoredTask;
import com.guilhermedosantoss.nexus.projects.domain.task.Task;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskDescription;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskTitle;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.util.Objects;
import java.util.Optional;

/**
 * O {@link CreateTaskUseCase} padrão.
 *
 * <p><b>A ordem, e o motivo dela.</b>
 *
 * <ol>
 *   <li>Antes de qualquer conexão: a matriz de permissões com o fato mais favorável ({@code
 *       TASK_CREATE} num projeto de que se participa). MEMBER e VIEWER não criam tarefa em lugar
 *       nenhum e são recusados aqui com {@code 403}. O título e a descrição são validados pelo
 *       domínio ({@code 400}).
 *   <li>Numa transação de tenant de escrita, na ordem de locks da ADR-006 ({@code projects →
 *       memberships → tasks}): o projeto {@code FOR SHARE}, com a participação de quem chama, para
 *       ele não poder ser arquivado até a confirmação enquanto outras tarefas dele continuam sendo
 *       gravadas ao mesmo tempo; depois as memberships de quem chama e do responsável, juntas,
 *       {@code FOR SHARE}.
 *   <li>A matriz de novo, com o papel travado: quem não lê o projeto recebe {@code 404}; quem o lê
 *       e não pode criar tarefas, {@code 403}; quem teve a membership terminada, {@code 404
 *       tenant.not_found}.
 *   <li>Um projeto arquivado recusa ({@code 409}).
 *   <li>O responsável, se houver, tem de poder sê-lo ({@link TaskAssigneeEligibility}): uma
 *       membership ativa e uma participação no projeto ({@code 422 task.assignee_not_participant})
 *       e um papel que pode ser responsável por tarefas ({@code 422 task.assignee_not_eligible}
 *       para um VIEWER, TSK-03); o banco confere a participação de novo ({@code
 *       tasks_assignee_fkey}).
 *   <li>A tarefa é inserida, nasce {@code TODO} na versão 0, e {@code task.created} é registrado,
 *       por último. Qualquer falha desfaz a transação inteira.
 * </ol>
 */
public final class DefaultCreateTaskUseCase implements CreateTaskUseCase {

  private final PermissionGuard guard;
  private final TenantTransactionRunner transactions;
  private final ProjectRevisions projects;
  private final TaskAssigneeEligibility eligibility;
  private final TaskStore tasks;
  private final LockMemberPairUseCase memberPair;
  private final ProjectChangeAuthority authority;
  private final RecordAuditEventUseCase audit;

  public DefaultCreateTaskUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      ProjectRevisions projects,
      ProjectAssignments assignments,
      TaskStore tasks,
      LockMemberPairUseCase memberPair,
      LockMembershipRoleUseCase membershipRole,
      RecordAuditEventUseCase audit) {
    this.guard = Objects.requireNonNull(guard, "guard");
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.projects = Objects.requireNonNull(projects, "projects");
    this.eligibility = new TaskAssigneeEligibility(guard, assignments);
    this.tasks = Objects.requireNonNull(tasks, "tasks");
    this.memberPair = Objects.requireNonNull(memberPair, "memberPair");
    this.authority = new ProjectChangeAuthority(guard, membershipRole);
    this.audit = Objects.requireNonNull(audit, "audit");
  }

  @Override
  public TaskDetails execute(CreateTaskCommand command) {
    Objects.requireNonNull(command, "command");
    guard.require(command.access(), Permission.TASK_CREATE, ResourceFacts.task(true, false));
    TaskTitle title = TaskTitle.of(command.title());
    Optional<TaskDescription> description = TaskDescription.of(command.description());
    TenantContext context = command.access().context();
    IdentityId caller = context.identityId();
    return transactions.execute(
        context,
        () -> {
          LockedProject locked =
              projects
                  .lockAgainstArchive(context.tenantId(), command.projectId(), caller)
                  .orElseThrow(ProjectNotFoundException::new);
          LockedMemberPair roles =
              memberPair.execute(new MemberPairQuery(context, command.assignee().orElse(caller)));
          authority.requireAllowed(
              roles.caller(), locked.changerAssigned(), Permission.TASK_CREATE);
          locked.project().requireActive();
          command
              .assignee()
              .ifPresent(assignee ->
                  eligibility.require(
                      context.tenantId(), command.projectId(), assignee, roles.other()));
          Task task =
              Task.create(
                  context.tenantId(),
                  command.projectId(),
                  title,
                  description,
                  command.assignee(),
                  command.dueDate(),
                  caller);
          StoredTask stored = tasks.insert(task);
          audit.execute(new AuditRecord(context, AuditAction.TASK_CREATED, task.id().toString()));
          return TaskViews.details(stored);
        });
  }
}

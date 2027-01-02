package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecord;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.organizations.application.dto.LockedMemberPair;
import com.guilhermedosantoss.nexus.organizations.application.dto.MemberPairQuery;
import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMemberPairUseCase;
import com.guilhermedosantoss.nexus.projects.application.dto.FieldChange;
import com.guilhermedosantoss.nexus.projects.application.dto.TaskDetails;
import com.guilhermedosantoss.nexus.projects.application.dto.UpdateTaskCommand;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectAssignments;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectRevisions;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectRevisions.LockedProject;
import com.guilhermedosantoss.nexus.projects.application.port.TaskStore;
import com.guilhermedosantoss.nexus.projects.application.port.TaskStore.Revision;
import com.guilhermedosantoss.nexus.projects.application.port.TaskStore.StoredTask;
import com.guilhermedosantoss.nexus.projects.domain.task.Task;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskDescription;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskStatus;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskTitle;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionDeniedException;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantNotFoundException;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * O {@link UpdateTaskUseCase} padrão (TSK-03).
 *
 * <p><b>Quem pode mudar o quê.</b> Cada parte da requisição precisa da própria permissão: o título,
 * a descrição e o prazo, {@code TASK_UPDATE}; o responsável, {@code TASK_ASSIGN}; a situação, que é
 * o progresso da tarefa (GOV-05), {@code TASK_UPDATE_PROGRESS}. Um MEMBER responsável, portanto,
 * muda a situação da própria tarefa e mais nada; uma requisição sem campo nenhum precisa da mais
 * fraca delas, {@code TASK_UPDATE_PROGRESS}.
 *
 * <p><b>A ordem, e o motivo dela.</b>
 *
 * <ol>
 *   <li>Antes de qualquer conexão: cada permissão pedida, com os fatos mais favoráveis, então um
 *       VIEWER, ou um MEMBER que envia um título, é recusado com {@code 403} sem chegar ao banco; o
 *       título e a descrição são validados pelo domínio ({@code 400}).
 *   <li>Numa transação de tenant de escrita, na ordem de locks da ADR-006 ({@code projects →
 *       memberships → tasks}): o projeto {@code FOR SHARE} (nenhum arquivamento e nenhuma mudança
 *       de participantes até a confirmação, enquanto outras tarefas dele continuam sendo gravadas);
 *       a tarefa é lida; depois a membership de quem chama e a do responsável que esta requisição
 *       tem de julgar, juntas, {@code FOR SHARE}: um responsável novo, ou o mantido numa tarefa que
 *       está sendo reaberta.
 *   <li>A matriz de novo, com o papel travado: {@code 404 project.not_found} para um projeto que
 *       quem chama não lê; {@code 404 task.not_found} para uma tarefa que não é dele; {@code 403}
 *       para uma parte que quem chama não pode mudar (se ele é o responsável se lê na tarefa como
 *       gravada); {@code 404 tenant.not_found} para uma membership que terminou.
 *   <li>Um projeto arquivado recusa ({@code 409 project.archived}): as tarefas dele são só de
 *       leitura.
 *   <li>O domínio aplica a mudança: um passo que a máquina de estados não permite responde {@code
 *       409 task.invalid_transition}.
 *   <li>O responsável é julgado ({@link TaskAssigneeEligibility}) quando muda para alguém e quando
 *       uma tarefa concluída é reaberta com o responsável que tinha: a reabertura não pode pôr um
 *       VIEWER de volta como responsável por trabalho aberto ({@code 422}).
 *   <li>A precondição {@code If-Match} contra a versão lida ({@code 428}, {@code 412}).
 *   <li>Uma requisição que não muda nada responde com a tarefa como gravada: sem versão e sem
 *       evento. Senão, a atualização compara a versão de novo ({@code 412} se outra pessoa gravou
 *       antes), e um evento é registrado por tipo de mudança, por último; qualquer falha desfaz
 *       tudo.
 * </ol>
 */
public final class DefaultUpdateTaskUseCase implements UpdateTaskUseCase {

  private final PermissionGuard guard;
  private final TenantTransactionRunner transactions;
  private final ProjectRevisions projects;
  private final TaskStore tasks;
  private final LockMemberPairUseCase memberPair;
  private final TaskAssigneeEligibility eligibility;
  private final RecordAuditEventUseCase audit;

  public DefaultUpdateTaskUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      ProjectRevisions projects,
      ProjectAssignments assignments,
      TaskStore tasks,
      LockMemberPairUseCase memberPair,
      RecordAuditEventUseCase audit) {
    this.guard = Objects.requireNonNull(guard, "guard");
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.projects = Objects.requireNonNull(projects, "projects");
    this.tasks = Objects.requireNonNull(tasks, "tasks");
    this.memberPair = Objects.requireNonNull(memberPair, "memberPair");
    this.eligibility = new TaskAssigneeEligibility(guard, assignments);
    this.audit = Objects.requireNonNull(audit, "audit");
  }

  @Override
  public TaskDetails execute(UpdateTaskCommand command) {
    Objects.requireNonNull(command, "command");
    TenantAccess access = command.access();
    Set<Permission> needed = permissionsFor(command);
    for (Permission permission : needed) {
      guard.require(access, permission, ResourceFacts.task(true, true));
    }
    Optional<TaskTitle> title =
        command.title().requested()
            ? Optional.of(TaskTitle.of(command.title().value()))
            : Optional.empty();
    FieldChange<TaskDescription> description =
        command.description().requested()
            ? FieldChange.to(TaskDescription.of(command.description().value()).orElse(null))
            : FieldChange.keep();
    TenantContext context = access.context();
    IdentityId caller = context.identityId();
    return transactions.execute(
        context,
        () -> {
          LockedProject locked =
              projects
                  .lockAgainstArchive(context.tenantId(), command.projectId(), caller)
                  .orElseThrow(ProjectNotFoundException::new);
          Optional<StoredTask> found =
              tasks
                  .find(context.tenantId(), command.taskId())
                  .filter(stored -> stored.task().projectId().equals(command.projectId()));
          Optional<IdentityId> judged = assigneeToJudge(command, found.map(StoredTask::task));
          LockedMemberPair roles =
              memberPair.execute(new MemberPairQuery(context, judged.orElse(caller)));
          TenantRole role = roles.caller().orElseThrow(TenantNotFoundException::new);
          boolean assigned = locked.changerAssigned();
          if (!guard
              .decideForRole(role, Permission.PROJECT_READ, ResourceFacts.project(assigned))
              .allowed()) {
            throw new ProjectNotFoundException();
          }
          StoredTask stored = found.orElseThrow(TaskNotFoundException::new);
          Task current = stored.task();
          ResourceFacts facts =
              ResourceFacts.task(assigned, current.assignee().filter(caller::equals).isPresent());
          for (Permission permission : needed) {
            if (!guard.decideForRole(role, permission, facts).allowed()) {
              throw new PermissionDeniedException();
            }
          }
          locked.project().requireActive();

          Change change = apply(current, command, title, description);
          change
              .assigneeToJudge()
              .ifPresent(assignee ->
                  eligibility.require(
                      context.tenantId(), command.projectId(), assignee, roles.other()));
          command.condition().requireMatch(stored.version(), StaleTaskVersionException::new);
          if (change.isEmpty()) {
            return TaskViews.details(stored);
          }
          Revision revision =
              tasks
                  .update(change.result(), stored.version())
                  .orElseThrow(StaleTaskVersionException::new);
          for (AuditAction action : change.actions()) {
            audit.execute(new AuditRecord(context, action, current.id().toString()));
          }
          return TaskViews.details(
              new StoredTask(
                  change.result(), revision.version(), stored.createdAt(), revision.updatedAt()));
        });
  }

  // As permissões de que as partes da requisição precisam; uma requisição vazia precisa da escrita
  // mais fraca.
  private static Set<Permission> permissionsFor(UpdateTaskCommand command) {
    Set<Permission> needed = EnumSet.noneOf(Permission.class);
    if (command.changesDetails()) {
      needed.add(Permission.TASK_UPDATE);
    }
    if (command.assignee().requested()) {
      needed.add(Permission.TASK_ASSIGN);
    }
    if (command.status().isPresent() || needed.isEmpty()) {
      needed.add(Permission.TASK_UPDATE_PROGRESS);
    }
    return needed;
  }

  // A membership que esta requisição tem de travar além da de quem chama: a do responsável novo, ou
  // a do mantido numa tarefa concluída que está sendo reaberta. É lida antes do lock, da tarefa
  // como gravada; uma mudança simultânea da tarefa avança a versão dela e faz a atualização falhar
  // (412).
  private static Optional<IdentityId> assigneeToJudge(
      UpdateTaskCommand command, Optional<Task> current) {
    if (command.assignee().requested()) {
      return Optional.ofNullable(command.assignee().value());
    }
    return current
        .filter(task -> isReopening(task.status(), command.status()))
        .flatMap(Task::assignee);
  }

  private static boolean isReopening(TaskStatus from, Optional<TaskStatus> to) {
    return from == TaskStatus.DONE && to.filter(TaskStatus.IN_PROGRESS::equals).isPresent();
  }

  private static Change apply(
      Task current,
      UpdateTaskCommand command,
      Optional<TaskTitle> title,
      FieldChange<TaskDescription> description) {
    Task result = current;
    if (command.changesDetails()) {
      FieldChange<LocalDate> due = command.dueDate();
      result =
          result
              .revise(
                  title.orElse(result.title()),
                  description.requested()
                      ? Optional.ofNullable(description.value())
                      : result.description(),
                  due.requested() ? Optional.ofNullable(due.value()) : result.dueDate())
              .orElse(result);
    }
    if (command.status().isPresent()) {
      result = result.transitionTo(command.status().get()).orElse(result);
    }
    if (command.assignee().requested()) {
      IdentityId assignee = command.assignee().value();
      result = (assignee == null ? result.unassign() : result.assignTo(assignee)).orElse(result);
    }
    return new Change(current, result);
  }

  /**
   * A tarefa antes e depois da requisição. O que mudou decide tudo o que vem depois: se é preciso
   * gravar, quais eventos registrar, se o responsável é julgado. Uma requisição que não muda nada
   * não registra nada.
   */
  private record Change(Task before, Task result) {

    /** O responsável a julgar: um novo, ou o mantido numa tarefa que está sendo reaberta. */
    Optional<IdentityId> assigneeToJudge() {
      boolean reopened = isReopening(before.status(), Optional.of(result.status()));
      return assigneeChanged() || reopened ? result.assignee() : Optional.empty();
    }

    boolean isEmpty() {
      return actions().isEmpty();
    }

    /**
     * Uma ação de auditoria por tipo de mudança, numa ordem fixa: detalhes, situação, responsável.
     */
    List<AuditAction> actions() {
      List<AuditAction> actions = new ArrayList<>();
      if (!result.title().equals(before.title())
          || !result.description().equals(before.description())
          || !result.dueDate().equals(before.dueDate())) {
        actions.add(AuditAction.TASK_UPDATED);
      }
      if (result.status() != before.status()) {
        actions.add(statusAction(before.status(), result.status()));
      }
      if (assigneeChanged()) {
        actions.add(
            result.assignee().isPresent()
                ? AuditAction.TASK_ASSIGNED
                : AuditAction.TASK_UNASSIGNED);
      }
      return actions;
    }

    private boolean assigneeChanged() {
      return !result.assignee().equals(before.assignee());
    }

    private static AuditAction statusAction(TaskStatus from, TaskStatus to) {
      if (to == TaskStatus.DONE) {
        return AuditAction.TASK_COMPLETED;
      }
      if (to == TaskStatus.CANCELED) {
        return AuditAction.TASK_CANCELED;
      }
      if (from == TaskStatus.DONE) {
        return AuditAction.TASK_REOPENED;
      }
      return AuditAction.TASK_STATUS_CHANGED;
    }
  }
}

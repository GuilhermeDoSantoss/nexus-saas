package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.projects.application.port.TaskStore;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.usecase.MembershipRoleChangedHandler;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.util.Objects;

/**
 * O lado das tarefas numa mudança de papel (TSK-03): quando o papel novo não pode mais ser
 * responsável por tarefas ({@code TASK_HOLD_ASSIGNMENT}, negada a VIEWER) e o anterior podia, as
 * tarefas abertas do membro ({@code TODO}, {@code IN_PROGRESS}, {@code BLOCKED}) em projetos ativos
 * ficam sem responsável, cada uma auditada como {@code task.unassigned}, com quem mudou o papel
 * como autor.
 *
 * <p><b>O que fica.</b> Tarefas concluídas e canceladas mantêm quem as fez: é histórico. As de
 * projetos arquivados não são tocadas: um projeto arquivado é só de leitura (GOV-05), e as tarefas
 * abertas dele não vão andar de qualquer modo. A participação no projeto também fica: um VIEWER
 * continua lendo o projeto. Uma promoção posterior não restaura nada; quem administra o projeto
 * atribui de novo.
 *
 * <p><b>Por que a matriz decide.</b> A regra é perguntada à matriz de permissões, e não escrita
 * aqui como "VIEWER", então quem pode ser responsável por tarefas tem uma definição só, usada
 * também ao atribuir e ao reabrir.
 *
 * <p><b>Locks.</b> Roda dentro da transação da mudança de papel, que tem a membership {@code FOR
 * UPDATE}. Quem atribui uma tarefa trava antes a membership do responsável {@code FOR SHARE}, então
 * ou confirma antes desta retirada (e é alcançado por ela) ou lê o papel novo e recusa. Os projetos
 * são lidos, e não travados: um arquivamento confirmado no mesmo instante pode deixar sem
 * responsável a tarefa aberta de um projeto recém-arquivado, o que mantém a regra e é auditado.
 */
public final class ReleaseTasksOnRoleChange implements MembershipRoleChangedHandler {

  private static final ResourceFacts PARTICIPANT = ResourceFacts.task(true, false);

  private final PermissionGuard guard;
  private final TaskUnassignment taskUnassignment;

  public ReleaseTasksOnRoleChange(
      PermissionGuard guard, TaskStore tasks, RecordAuditEventUseCase audit) {
    this.guard = Objects.requireNonNull(guard, "guard");
    this.taskUnassignment = new TaskUnassignment(tasks, audit);
  }

  @Override
  public void roleChanged(
      TenantContext context, IdentityId member, TenantRole previous, TenantRole current) {
    Objects.requireNonNull(context, "context");
    Objects.requireNonNull(member, "member");
    if (mayHoldTasks(previous) && !mayHoldTasks(current)) {
      taskUnassignment.openInActiveProjects(context, member);
    }
  }

  private boolean mayHoldTasks(TenantRole role) {
    Objects.requireNonNull(role, "role");
    return guard.decideForRole(role, Permission.TASK_HOLD_ASSIGNMENT, PARTICIPANT).allowed();
  }
}

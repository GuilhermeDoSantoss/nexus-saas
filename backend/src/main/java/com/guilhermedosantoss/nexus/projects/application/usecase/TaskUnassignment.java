package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecord;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.projects.application.port.TaskStore;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskId;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.util.List;
import java.util.Objects;

/**
 * As tarefas que um participante deixa para trás (GOV-05, decidida em 2026-12-25): quando alguém
 * deixa de participar de um projeto, ou sai da organização, toda tarefa de que é responsável fica
 * sem responsável na mesma transação, projetos arquivados incluídos, e cada uma é auditada como
 * {@code task.unassigned}, com quem causou a saída como autor. A própria tarefa, a situação e o
 * histórico dela ficam.
 *
 * <p><b>Ordem.</b> É chamada antes de a participação ser retirada: a chave estrangeira {@code
 * tasks_assignee_fkey} recusa retirar uma linha de {@code project_members} para a qual uma tarefa
 * ainda aponta, então um caminho que esquecesse este passo falha às claras, em vez de perder a
 * trilha de auditoria. Quem chama já tem o lock da membership do membro (compartilhado quando um
 * participante é retirado, para atualização quando o membro sai), que todo mundo que grava um
 * responsável pega primeiro (ADR-006, ordem emendada em 2026-12-25), então gravar estas linhas aqui
 * não pode formar um ciclo de espera.
 */
final class TaskUnassignment {

  private final TaskStore tasks;
  private final RecordAuditEventUseCase audit;

  TaskUnassignment(TaskStore tasks, RecordAuditEventUseCase audit) {
    this.tasks = Objects.requireNonNull(tasks, "tasks");
    this.audit = Objects.requireNonNull(audit, "audit");
  }

  /** {@code member} deixa de participar de {@code project}. */
  void fromProject(TenantContext context, ProjectId project, IdentityId member) {
    record(context, tasks.unassignInProject(context.tenantId(), project, member));
  }

  /** {@code member} sai da organização. */
  void everywhere(TenantContext context, IdentityId member) {
    record(context, tasks.unassignEverywhere(context.tenantId(), member));
  }

  /**
   * {@code member} não pode mais ser responsável por tarefas: só as abertas dele, em projetos
   * ativos (TSK-03).
   */
  void openInActiveProjects(TenantContext context, IdentityId member) {
    record(context, tasks.unassignOpenInActiveProjects(context.tenantId(), member));
  }

  private void record(TenantContext context, List<TaskId> unassigned) {
    for (TaskId task : unassigned) {
      audit.execute(new AuditRecord(context, AuditAction.TASK_UNASSIGNED, task.toString()));
    }
  }
}

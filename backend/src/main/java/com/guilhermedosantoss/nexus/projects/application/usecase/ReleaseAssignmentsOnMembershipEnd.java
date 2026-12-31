package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecord;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectAssignments;
import com.guilhermedosantoss.nexus.projects.application.port.TaskStore;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.usecase.MembershipEndedHandler;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.util.Objects;

/**
 * O lado dos projetos quando um membro sai da organização (GOV-05 Q6, PRJ-05): toda participação
 * dele é removida, inclusive em projetos arquivados, e cada remoção é auditada como {@code
 * project.member_unassigned}, com o administrador que removeu o membro como autor.
 *
 * <p><b>Por quê.</b> Uma membership revogada já não vê nada, mas a mesma linha volta a ficar ativa
 * quando a pessoa aceita um novo convite ({@code ACC-04}); as participações deixadas para trás
 * devolveriam a ela os projetos que tinha, com o papel novo que recebesse. Removê-las aqui faz a
 * volta começar do zero.
 *
 * <p><b>Locks.</b> Roda dentro da transação da remoção, que já tem a membership {@code FOR UPDATE}.
 * Apaga linhas de {@code project_members} sem travar projetos: todo outro escritor dessas linhas
 * trava antes a membership do alvo ({@link
 * com.guilhermedosantoss.nexus.projects.application.port.ProjectAssignments}), então ninguém pode
 * estar com elas enquanto espera por algo que esta transação tem. As tarefas do membro ficam antes
 * sem responsável, cada uma auditada como {@code task.unassigned} ({@link TaskUnassignment}).
 */
public final class ReleaseAssignmentsOnMembershipEnd implements MembershipEndedHandler {

  private final ProjectAssignments assignments;
  private final TaskUnassignment taskUnassignment;
  private final RecordAuditEventUseCase audit;

  public ReleaseAssignmentsOnMembershipEnd(
      ProjectAssignments assignments, TaskStore tasks, RecordAuditEventUseCase audit) {
    this.assignments = Objects.requireNonNull(assignments, "assignments");
    this.taskUnassignment = new TaskUnassignment(tasks, audit);
    this.audit = Objects.requireNonNull(audit, "audit");
  }

  @Override
  public void membershipEnded(TenantContext context, IdentityId member) {
    Objects.requireNonNull(context, "context");
    Objects.requireNonNull(member, "member");
    // As tarefas primeiro: tasks_assignee_fkey recusa remover uma participação que uma tarefa ainda
    // aponta.
    taskUnassignment.everywhere(context, member);
    for (ProjectId project : assignments.unassignEverywhere(context.tenantId(), member)) {
      audit.execute(
          new AuditRecord(
              context,
              AuditAction.PROJECT_MEMBER_UNASSIGNED,
              AssignmentIdentifier.of(project, member)));
    }
  }
}

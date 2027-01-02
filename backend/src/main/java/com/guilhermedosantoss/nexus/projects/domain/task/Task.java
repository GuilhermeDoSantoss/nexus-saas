package com.guilhermedosantoss.nexus.projects.domain.task;

import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;

/**
 * Uma tarefa de um projeto (TSK-01, GOV-05, GOV-13). É imutável: toda mudança devolve uma tarefa
 * nova, ou nada quando a mudança deixaria a tarefa como está, então quem chama nunca grava,
 * versiona ou audita uma mudança que não muda nada.
 *
 * <p><b>Invariantes mantidos aqui.</b> Uma tarefa pertence a uma organização e a um projeto por
 * toda a vida e lembra quem a criou. Nasce {@link TaskStatus#TODO}. A situação só anda pelas
 * transições de {@link TaskStatus}; qualquer outro passo é recusado com {@link
 * InvalidTaskTransitionException}, seja qual for o papel. O prazo é uma data do calendário,
 * opcional, sem hora, sem fuso e sem lembrete (GOV-13).
 *
 * <p><b>Invariantes mantidos em outro lugar, de propósito.</b> Quem pode mudar o quê (a matriz de
 * permissões, inclusive que um MEMBER responsável só muda a situação), que as tarefas de um projeto
 * arquivado são só de leitura, e que um responsável participa do projeto: o domínio não tem como
 * ver papéis, a situação do projeto ou as participações. Os casos de uso decidem os dois primeiros;
 * o banco recusa um responsável que não participa do projeto (constraint {@code
 * tasks_assignee_fkey} sobre {@code project_members}).
 */
public final class Task {

  private final TenantId tenantId;
  private final TaskId id;
  private final ProjectId projectId;
  private final TaskTitle title;
  private final TaskDescription description;
  private final TaskStatus status;
  private final IdentityId assignee;
  private final LocalDate dueDate;
  private final IdentityId createdBy;

  private Task(
      TenantId tenantId,
      TaskId id,
      ProjectId projectId,
      TaskTitle title,
      TaskDescription description,
      TaskStatus status,
      IdentityId assignee,
      LocalDate dueDate,
      IdentityId createdBy) {
    this.tenantId = Objects.requireNonNull(tenantId, "tenantId");
    this.id = Objects.requireNonNull(id, "id");
    this.projectId = Objects.requireNonNull(projectId, "projectId");
    this.title = Objects.requireNonNull(title, "title");
    this.description = description;
    this.status = Objects.requireNonNull(status, "status");
    this.assignee = assignee;
    this.dueDate = dueDate;
    this.createdBy = Objects.requireNonNull(createdBy, "createdBy");
  }

  /** Uma tarefa nova, {@link TaskStatus#TODO}, com um identificador novo. */
  public static Task create(
      TenantId tenantId,
      ProjectId projectId,
      TaskTitle title,
      Optional<TaskDescription> description,
      Optional<IdentityId> assignee,
      Optional<LocalDate> dueDate,
      IdentityId createdBy) {
    return new Task(
        tenantId,
        TaskId.generate(),
        projectId,
        title,
        description.orElse(null),
        TaskStatus.TODO,
        assignee.orElse(null),
        dueDate.orElse(null),
        createdBy);
  }

  /**
   * Uma tarefa como gravada; o banco já mantém os invariantes, e o construtor os confere de novo.
   */
  public static Task stored(
      TenantId tenantId,
      TaskId id,
      ProjectId projectId,
      TaskTitle title,
      Optional<TaskDescription> description,
      TaskStatus status,
      Optional<IdentityId> assignee,
      Optional<LocalDate> dueDate,
      IdentityId createdBy) {
    return new Task(
        tenantId,
        id,
        projectId,
        title,
        description.orElse(null),
        status,
        assignee.orElse(null),
        dueDate.orElse(null),
        createdBy);
  }

  /**
   * A tarefa levada a {@code next}, ou vazio quando ela já está nessa situação (nenhuma transição).
   *
   * @throws InvalidTaskTransitionException se a máquina de estados não permite o passo
   */
  public Optional<Task> transitionTo(TaskStatus next) {
    Objects.requireNonNull(next, "next");
    if (next == status) {
      return Optional.empty();
    }
    if (!status.allowsTransitionTo(next)) {
      throw new InvalidTaskTransitionException();
    }
    return Optional.of(
        new Task(tenantId, id, projectId, title, description, next, assignee, dueDate, createdBy));
  }

  /**
   * A tarefa com detalhes novos, ou vazio quando são os que ela já tem. A situação e o responsável
   * não mudam aqui.
   */
  public Optional<Task> revise(
      TaskTitle newTitle,
      Optional<TaskDescription> newDescription,
      Optional<LocalDate> newDueDate) {
    Objects.requireNonNull(newTitle, "newTitle");
    Objects.requireNonNull(newDescription, "newDescription");
    Objects.requireNonNull(newDueDate, "newDueDate");
    if (title.equals(newTitle)
        && description().equals(newDescription)
        && dueDate().equals(newDueDate)) {
      return Optional.empty();
    }
    return Optional.of(
        new Task(
            tenantId,
            id,
            projectId,
            newTitle,
            newDescription.orElse(null),
            status,
            assignee,
            newDueDate.orElse(null),
            createdBy));
  }

  /** A tarefa com {@code member} como responsável, ou vazio quando já é dele. */
  public Optional<Task> assignTo(IdentityId member) {
    Objects.requireNonNull(member, "member");
    if (member.equals(assignee)) {
      return Optional.empty();
    }
    return Optional.of(
        new Task(tenantId, id, projectId, title, description, status, member, dueDate, createdBy));
  }

  /** A tarefa sem responsável, ou vazio quando já não tem nenhum. */
  public Optional<Task> unassign() {
    if (assignee == null) {
      return Optional.empty();
    }
    return Optional.of(
        new Task(tenantId, id, projectId, title, description, status, null, dueDate, createdBy));
  }

  public TenantId tenantId() {
    return tenantId;
  }

  public TaskId id() {
    return id;
  }

  public ProjectId projectId() {
    return projectId;
  }

  public TaskTitle title() {
    return title;
  }

  public Optional<TaskDescription> description() {
    return Optional.ofNullable(description);
  }

  public TaskStatus status() {
    return status;
  }

  public Optional<IdentityId> assignee() {
    return Optional.ofNullable(assignee);
  }

  public Optional<LocalDate> dueDate() {
    return Optional.ofNullable(dueDate);
  }

  public IdentityId createdBy() {
    return createdBy;
  }
}

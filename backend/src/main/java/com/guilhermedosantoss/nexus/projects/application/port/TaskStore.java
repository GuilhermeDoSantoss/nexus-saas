package com.guilhermedosantoss.nexus.projects.application.port;

import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.task.Task;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * O armazenamento das tarefas ({@code tasks}, TSK-01).
 *
 * <p>Todo método roda dentro de uma transação de tenant da organização da tarefa e falha fora de
 * uma; as escritas precisam da de escrita. Ele grava o que o domínio decidiu e mais nada: a
 * situação nunca é calculada aqui, a versão e as datas são do banco, e uma atualização só vale para
 * a versão que quem chama leu. O banco recusa uma tarefa cujo projeto ou autor é de outra
 * organização e um responsável que não participa do projeto.
 */
public interface TaskStore {

  /** Grava uma tarefa nova e a devolve como gravada (versão 0, a hora do banco). */
  StoredTask insert(Task task);

  /** A tarefa, ou vazio quando nenhuma tarefa da organização tem esse identificador. */
  Optional<StoredTask> find(TenantId tenantId, TaskId taskId);

  /**
   * Grava a tarefa mudada, só se a versão gravada ainda é {@code readVersion}.
   *
   * @return a nova versão e a data da mudança, ou vazio quando a versão não correspondia mais
   */
  Optional<Revision> update(Task changed, long readVersion);

  /**
   * Deixa sem responsável toda tarefa do projeto que é de {@code member}, antes de a participação
   * dele ser retirada: sem isso, a chave estrangeira para {@code project_members} recusa a
   * retirada.
   *
   * @return as tarefas que ficaram sem responsável, na ordem do identificador
   */
  List<TaskId> unassignInProject(TenantId tenantId, ProjectId projectId, IdentityId member);

  /**
   * Deixa sem responsável toda tarefa da organização que é de {@code member}, projetos arquivados
   * incluídos, quando a membership dele termina.
   *
   * @return as tarefas que ficaram sem responsável, na ordem do identificador
   */
  List<TaskId> unassignEverywhere(TenantId tenantId, IdentityId member);

  /**
   * Deixa sem responsável as tarefas abertas ({@code TODO}, {@code IN_PROGRESS}, {@code BLOCKED})
   * de {@code member} nos projetos ativos da organização, para um membro cujo papel novo não pode
   * mais ser responsável por tarefas (TSK-03). Tarefas concluídas e canceladas, e as de projetos
   * arquivados, mantêm o responsável. Cada tarefa mudada avança uma versão.
   *
   * @return as tarefas que ficaram sem responsável, na ordem do identificador; vazio quando não
   *     havia nenhuma
   */
  List<TaskId> unassignOpenInActiveProjects(TenantId tenantId, IdentityId member);

  /**
   * Uma tarefa como gravada.
   *
   * @param task a tarefa
   * @param version a versão que uma mudança tem de nomear ({@code If-Match})
   * @param createdAt quando foi criada, pela hora do banco
   * @param updatedAt quando mudou pela última vez, pela hora do banco
   */
  record StoredTask(Task task, long version, Instant createdAt, Instant updatedAt) {

    public StoredTask {
      Objects.requireNonNull(task, "task");
      Objects.requireNonNull(createdAt, "createdAt");
      Objects.requireNonNull(updatedAt, "updatedAt");
    }
  }

  /**
   * O resultado de uma atualização.
   *
   * @param version a nova versão
   * @param updatedAt a data da mudança
   */
  record Revision(long version, Instant updatedAt) {}
}

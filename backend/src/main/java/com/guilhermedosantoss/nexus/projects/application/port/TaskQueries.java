package com.guilhermedosantoss.nexus.projects.application.port;

import com.guilhermedosantoss.nexus.projects.application.dto.TaskCursor;
import com.guilhermedosantoss.nexus.projects.application.dto.TaskDetails;
import com.guilhermedosantoss.nexus.projects.application.dto.TaskFilter;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskId;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.List;
import java.util.Optional;

/**
 * A leitura de tarefas (TSK-02). Todo método roda dentro de uma transação de tenant da organização
 * e falha fora de uma. Quem pode ler é decidido antes, no projeto; estas consultas só leem as
 * tarefas de um projeto que quem chama pode ler.
 */
public interface TaskQueries {

  /**
   * Até {@link PageRequest#rowsToRead()} tarefas do projeto que correspondem ao filtro, da mais
   * recente à mais antiga, com desempate pelo identificador, estritamente depois da posição da
   * página: uma consulta, sem contagem, com o filtro na mesma consulta, para uma página nunca vir
   * curta porque outras tarefas foram filtradas.
   */
  List<TaskDetails> page(
      TenantId tenantId, ProjectId projectId, TaskFilter filter, PageRequest<TaskCursor> page);

  /** A tarefa, só se ela é do projeto; vazio em qualquer outro caso. */
  Optional<TaskDetails> find(TenantId tenantId, ProjectId projectId, TaskId taskId);
}

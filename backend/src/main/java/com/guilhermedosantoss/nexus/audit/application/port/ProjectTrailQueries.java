package com.guilhermedosantoss.nexus.audit.application.port;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditCursor;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditEntry;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.List;
import java.util.UUID;

/**
 * Lê o que a trilha guarda sobre um projeto (PRJ-06), separado de {@link AuditTrailQueries}: aquela
 * filtra a trilha da organização inteira, do mais novo ao mais antigo; esta parte de um projeto e
 * anda no sentido contrário. Roda na transação de tenant de {@code tenantId}; a Row-Level Security
 * mantém fora de alcance o que é de outra organização.
 */
public interface ProjectTrailQueries {

  /**
   * No máximo {@code page.rowsToRead()} eventos do projeto e das participações dele, do mais antigo
   * ao mais novo, com desempate pelo identificador, estritamente depois de {@code page.after()}
   * quando presente. Nunca um evento de tarefa, de pagamento ou de outro projeto. O nome do autor
   * vem vazio, para quem chama preencher.
   *
   * <p>Não confere se o projeto existe nem se quem pede pode lê-lo: um projeto sem eventos responde
   * vazio, como um que não existe.
   */
  List<AuditEntry> page(TenantId tenantId, UUID projectId, PageRequest<AuditCursor> page);
}

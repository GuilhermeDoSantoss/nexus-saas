package com.guilhermedosantoss.nexus.audit.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditEntry;
import com.guilhermedosantoss.nexus.audit.application.dto.ProjectTrailQuery;
import com.guilhermedosantoss.nexus.audit.application.port.ProjectTrailQueries;
import com.guilhermedosantoss.nexus.shared.application.dto.KeysetSlice;
import java.util.Objects;

/**
 * Implementação padrão de {@link ReadProjectTrailUseCase}: uma consulta, na transação de quem
 * chama, e o corte da página. Não abre transação própria: a organização, o prazo e a conexão são os
 * de quem já autorizou a leitura.
 */
public final class DefaultReadProjectTrailUseCase implements ReadProjectTrailUseCase {

  private final ProjectTrailQueries trail;

  public DefaultReadProjectTrailUseCase(ProjectTrailQueries trail) {
    this.trail = Objects.requireNonNull(trail, "trail");
  }

  @Override
  public KeysetSlice<AuditEntry> execute(ProjectTrailQuery query) {
    Objects.requireNonNull(query, "query");
    return KeysetSlice.of(
        trail.page(query.tenantId(), query.projectId(), query.page()), query.page());
  }
}

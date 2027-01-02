package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import com.guilhermedosantoss.nexus.projects.application.dto.ProjectPage;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.List;

/**
 * Uma página dos projetos que quem chama pode ler, do mais recente ao mais antigo, e o cursor da
 * próxima, ou {@code null} na última. Os itens não trazem a versão: uma mudança começa pela leitura
 * do projeto, cujo {@code ETag} a nomeia.
 */
public record ProjectPageResponse(List<ProjectResponse> items, String nextCursor) {

  static ProjectPageResponse of(ProjectPage page, TenantId tenantId) {
    return new ProjectPageResponse(
        page.projects().stream().map(ProjectResponse::of).toList(),
        page.continueAfter()
            .map(position -> ProjectCursorCodec.encode(position, tenantId))
            .orElse(null));
  }
}

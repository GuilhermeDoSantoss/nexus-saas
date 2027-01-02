package com.guilhermedosantoss.nexus.projects.application.dto;

import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import java.util.Objects;

/**
 * Pedido de uma página dos projetos que quem chama pode ler (PRJ-02).
 *
 * @param access o acesso já resolvido de quem chama; nunca montado com entrada do cliente
 * @param page de onde continuar e quantos projetos devolver
 */
public record ListProjectsQuery(TenantAccess access, PageRequest<ProjectCursor> page) {

  public ListProjectsQuery {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(page, "page");
  }
}

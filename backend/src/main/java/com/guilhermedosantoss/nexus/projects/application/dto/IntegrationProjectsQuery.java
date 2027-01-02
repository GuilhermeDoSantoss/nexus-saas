package com.guilhermedosantoss.nexus.projects.application.dto;

import com.guilhermedosantoss.nexus.shared.application.dto.IntegrationAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import java.util.Objects;

/**
 * Uma página dos projetos da organização, pedida por uma integração ({@code API-07}).
 *
 * @param access a organização resolvida para o service principal; nunca montada com entrada do
 *     cliente
 * @param page de onde continuar e quantos projetos devolver
 */
public record IntegrationProjectsQuery(IntegrationAccess access, PageRequest<ProjectCursor> page) {

  public IntegrationProjectsQuery {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(page, "page");
  }
}

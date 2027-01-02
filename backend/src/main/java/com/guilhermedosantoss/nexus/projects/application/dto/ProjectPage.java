package com.guilhermedosantoss.nexus.projects.application.dto;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Uma página dos projetos que um membro pode ler, do mais recente ao mais antigo, e onde a próxima
 * começa.
 *
 * @param projects a página, com no máximo o tamanho pedido
 * @param continueAfter a posição depois do último projeto mostrado; vazia na última página
 */
public record ProjectPage(List<ProjectDetails> projects, Optional<ProjectCursor> continueAfter) {

  public ProjectPage {
    projects = List.copyOf(Objects.requireNonNull(projects, "projects"));
    Objects.requireNonNull(continueAfter, "continueAfter");
  }
}

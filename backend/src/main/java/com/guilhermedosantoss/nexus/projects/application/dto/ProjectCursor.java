package com.guilhermedosantoss.nexus.projects.application.dto;

import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import java.time.Instant;
import java.util.Objects;

/**
 * Posição na lista de projetos (PRJ-02, {@code API-02}): a data de criação e o identificador do
 * último projeto da página anterior. A ordem total da lista é do mais recente ao mais antigo, com
 * desempate pelo identificador, então dois projetos criados no mesmo microssegundo nunca trocam de
 * lugar entre páginas.
 *
 * <p>É uma posição, nunca uma permissão: o alcance é decidido de novo a cada página, então um
 * cursor guardado por um membro que perdeu o acesso não mostra nada que ele não deva mais ver.
 *
 * @param createdAt a data de criação do último projeto mostrado, na precisão de microssegundos do
 *     banco
 * @param id o identificador do último projeto mostrado
 */
public record ProjectCursor(Instant createdAt, ProjectId id) {

  public ProjectCursor {
    Objects.requireNonNull(createdAt, "createdAt");
    Objects.requireNonNull(id, "id");
  }
}

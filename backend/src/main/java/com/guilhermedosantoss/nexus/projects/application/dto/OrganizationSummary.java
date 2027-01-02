package com.guilhermedosantoss.nexus.projects.application.dto;

import java.util.Objects;
import java.util.OptionalLong;

/**
 * O resumo de uma organização como um membro pode vê-lo ({@code WEB-05}).
 *
 * @param scope quais projetos os números cobrem: todos os da organização, ou só aqueles de que o
 *     membro participa. Quem mostra os números tem de dizer isso, ou um membro leria "2 projetos
 *     ativos" como o tamanho da organização
 * @param work os projetos e as tarefas dentro desse alcance
 * @param activeMembers quantos membros ativos a organização tem; vazio quando o papel de quem chama
 *     não pode ver os colaboradores, o que não é o mesmo que zero
 */
public record OrganizationSummary(
    ProjectReadScope scope, WorkIndicators work, OptionalLong activeMembers) {

  public OrganizationSummary {
    Objects.requireNonNull(scope, "scope");
    Objects.requireNonNull(work, "work");
    Objects.requireNonNull(activeMembers, "activeMembers");
  }
}

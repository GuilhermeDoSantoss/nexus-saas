package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import com.guilhermedosantoss.nexus.projects.application.dto.OrganizationSummary;
import com.guilhermedosantoss.nexus.projects.application.dto.WorkIndicators;

/**
 * O resumo de uma organização como a API do navegador o mostra ({@code WEB-05}). Só números: nenhum
 * nome, identificador ou data de um projeto, de uma tarefa ou de uma pessoa.
 *
 * <p>{@code scope} diz o que os projetos e as tarefas cobrem: {@code ORGANIZATION} para todos,
 * {@code ASSIGNED} para aqueles de que quem chama participa. {@code activeMembers} é {@code null}
 * para um papel que não pode ver os colaboradores, nunca zero.
 */
public record OrganizationSummaryResponse(
    String scope, ProjectCounts projects, TaskCounts tasks, Long activeMembers) {

  /** Os projetos do alcance, por situação. */
  public record ProjectCounts(long active, long archived) {}

  /**
   * As tarefas dos projetos ativos do alcance, por situação. {@code overdue} é uma parte das
   * abertas ({@code todo}, {@code inProgress} e {@code blocked}), e não uma soma a elas.
   */
  public record TaskCounts(
      long todo, long inProgress, long blocked, long done, long canceled, long overdue) {}

  static OrganizationSummaryResponse of(OrganizationSummary summary) {
    WorkIndicators work = summary.work();
    return new OrganizationSummaryResponse(
        summary.scope().name(),
        new ProjectCounts(work.activeProjects(), work.archivedProjects()),
        new TaskCounts(
            work.todo(),
            work.inProgress(),
            work.blocked(),
            work.done(),
            work.canceled(),
            work.overdue()),
        summary.activeMembers().isPresent() ? summary.activeMembers().getAsLong() : null);
  }
}

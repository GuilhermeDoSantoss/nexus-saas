package com.guilhermedosantoss.nexus.projects.application.dto;

/**
 * Os números do trabalho que um membro pode ler em uma organização ({@code WEB-05}), tirados de uma
 * fotografia só.
 *
 * <p>As tarefas contadas são só as de projetos <em>ativos</em>. Um projeto arquivado é só de
 * leitura ({@code FR-PRJ-07}): uma tarefa deixada aberta ou atrasada nele não pode mais ser
 * trabalhada, e contá-la manteria na tela, para sempre, um aviso que ninguém pode resolver.
 *
 * @param activeProjects os projetos que podem ser lidos e estão ativos
 * @param archivedProjects os projetos que podem ser lidos e estão arquivados; distingue uma
 *     organização que nunca teve projeto de uma que terminou os que tinha
 * @param todo as tarefas em {@code TODO}
 * @param inProgress as tarefas em {@code IN_PROGRESS}
 * @param blocked as tarefas em {@code BLOCKED}
 * @param done as tarefas em {@code DONE}
 * @param canceled as tarefas em {@code CANCELED}; nem pendentes nem concluídas
 * @param overdue as tarefas abertas cujo prazo é anterior ao dia de quem lê; também são contadas na
 *     situação delas, então isto é uma parte das abertas e nunca uma soma a elas
 */
public record WorkIndicators(
    long activeProjects,
    long archivedProjects,
    long todo,
    long inProgress,
    long blocked,
    long done,
    long canceled,
    long overdue) {}

package com.guilhermedosantoss.nexus.projects.application.dto;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Quem pede o resumo de uma organização, e que dia é para essa pessoa.
 *
 * @param access o acesso já resolvido de quem chama à organização
 * @param today o dia do calendário de quem lê. Um prazo é um dia sem hora nem fuso horário ({@code
 *     GOV-13}), então saber se já passou depende de onde a pessoa está: o servidor não tem como
 *     saber, e por isso o dia faz parte da pergunta. Ele só move o limite de uma contagem sobre
 *     tarefas que quem chama pode ler, então um dia errado ou falso não revela nada
 */
public record GetOrganizationSummaryQuery(TenantAccess access, LocalDate today) {

  public GetOrganizationSummaryQuery {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(today, "today");
  }
}

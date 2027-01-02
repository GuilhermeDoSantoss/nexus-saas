package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * Os números com que o painel de uma organização abre, na API do navegador ({@code WEB-05}, {@code
 * GOV-41}). Exige sessão; a organização vem da rota, pelo resolvedor de acesso.
 *
 * <p>Todo papel o lê, cada um sobre o que pode ler: os mesmos projetos que a lista de projetos
 * mostra a ele, as tarefas dos ativos, e o número de membros só para um papel que pode ver os
 * colaboradores. A resposta diz o alcance, para uma tela nunca apresentar os projetos de um membro
 * como a organização inteira.
 *
 * <p>{@code today} é obrigatório porque o servidor não tem como saber: um prazo é um dia sem fuso
 * horário, e perto da meia-noite o dia de quem lê não é o do servidor.
 *
 * <p>Respostas comuns: {@code 401} sem sessão; {@code 404 tenant.not_found} sem uma membership
 * ativa; {@code 403 tenant.suspended}; {@code 400 request.invalid_parameter} quando {@code today}
 * falta ou não é um dia. Nunca é guardado em cache ({@code no-store}). Não é exposto na API de
 * integração.
 */
public interface OrganizationSummaryAPI {

  String SUMMARY_PATH = "/app/api/v1/organizations/{tenantId}/summary";

  @Tag(name = "Organizações")
  @Operation(
      operationId = "getOrganizationSummary",
      summary = "Resumo da organização",
      description =
          "Totais para o dashboard, contados no banco sobre o que o papel pode ler. `scope` diz o"
              + " recorte: `ORGANIZATION` (todos os projetos, OWNER e ADMIN) ou `ASSIGNED` (os"
              + " projetos de que a pessoa participa). As tarefas são as dos projetos ativos;"
              + " `overdue` são as abertas com prazo anterior a `today`, já contadas no próprio"
              + " estado. `activeMembers` é `null` para quem não pode ver os colaboradores.")
  @ApiResponse(
      responseCode = "200",
      description = "Totais no momento da leitura",
      content =
          @Content(
              schema = @Schema(implementation = OrganizationSummaryResponse.class),
              examples =
                  @ExampleObject(
                      value =
                          """
                          {"scope": "ORGANIZATION", "projects": {"active": 3, "archived": 1},
                           "tasks": {"todo": 7, "inProgress": 4, "blocked": 1, "done": 12, "canceled": 2, "overdue": 3},
                           "activeMembers": 6}
                          """)))
  @GetMapping(path = SUMMARY_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
  ResponseEntity<OrganizationSummaryResponse> summary(
      TenantAccess access,
      @Parameter(
              description =
                  "O dia de hoje no calendário de quem lê (`AAAA-MM-DD`). Prazo é um dia sem fuso:"
                      + " só quem lê sabe que dia é.",
              schema = @Schema(type = "string", format = "date"),
              example = "2026-12-28")
          @RequestParam(name = "today")
          CalendarDay today);
}

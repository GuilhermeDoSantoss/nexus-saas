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
 * The numbers the dashboard of an organization opens with, browser API ({@code WEB-05}, {@code
 * GOV-41}). Session required; the organization comes from the route through the tenant resolver.
 *
 * <p>Every role reads it, each one over what it may read: the same projects the project list shows
 * it, the tasks of the active ones, and the number of members only for a role that may see the
 * collaborators. The answer names the scope, so a screen never presents a member's projects as the
 * whole organization.
 *
 * <p>{@code today} is required because the server cannot know it: a due date is a day without a
 * time zone, and near midnight the reader's day is not the server's.
 *
 * <p>Common answers: {@code 401} without a session; {@code 404 tenant.not_found} without an active
 * membership; {@code 403 tenant.suspended}; {@code 400 request.invalid_parameter} when {@code
 * today} is missing or is not a day. Never cached ({@code no-store}). Not exposed on the
 * integration API.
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

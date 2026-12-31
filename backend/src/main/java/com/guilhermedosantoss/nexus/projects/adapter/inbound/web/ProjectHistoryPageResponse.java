package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditCursor;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectHistoryEntry;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectHistoryEntry.Person;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.application.dto.KeysetSlice;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;

/**
 * Uma página do histórico de um projeto (PRJ-06), do evento mais antigo ao mais novo; {@code
 * nextCursor} é {@code null} na última. Nunca um e-mail, um código de atendimento ou o valor antigo
 * ou novo de um campo.
 */
public record ProjectHistoryPageResponse(List<Item> items, String nextCursor) {

  /**
   * Um acontecimento: o quê, quando, quem fez e, quando alguém entrou ou saiu do projeto, quem foi
   * ({@code null} nas outras ações).
   */
  @Schema(name = "ProjectHistoryEvent")
  public record Item(String id, Instant occurredAt, String action, Actor actor, Member member) {}

  /**
   * Quem fez. {@code kind} diz que tipo de autor é, com os mesmos valores da trilha de auditoria;
   * só uma identidade tem identificador e nome.
   */
  @Schema(name = "ProjectHistoryActor")
  public record Actor(String kind, String identityId, String currentDisplayName) {}

  /** Quem entrou ou saiu do projeto. */
  @Schema(name = "ProjectHistoryMember")
  public record Member(String identityId, String currentDisplayName) {}

  static ProjectHistoryPageResponse of(
      KeysetSlice<ProjectHistoryEntry> page, TenantId tenantId, ProjectId projectId) {
    return new ProjectHistoryPageResponse(
        page.items().stream().map(ProjectHistoryPageResponse::item).toList(),
        page.continueAfter(event -> new AuditCursor(event.occurredAt(), event.id()))
            .map(last -> ProjectHistoryCursorCodec.encode(last, tenantId, projectId))
            .orElse(null));
  }

  private static Item item(ProjectHistoryEntry event) {
    return new Item(
        event.id().toString(),
        event.occurredAt(),
        event.action(),
        new Actor(
            event.actorKind().name(),
            event.actor().map(ProjectHistoryPageResponse::identifier).orElse(null),
            event.actor().flatMap(Person::currentName).orElse(null)),
        event
            .member()
            .map(member -> new Member(identifier(member), member.currentName().orElse(null)))
            .orElse(null));
  }

  private static String identifier(Person person) {
    return person.identityId().toString();
  }
}

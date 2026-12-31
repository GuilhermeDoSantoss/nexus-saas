package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.projects.application.dto.ProjectCursor;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.adapter.inbound.web.OpaqueCursor;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * O cursor da lista de projetos (PRJ-02, FR-API-04): vai e volta na precisão do banco, cabe no
 * tamanho máximo compartilhado e é recusado para outra organização, outra lista ou uma edição que
 * não guarda uma posição.
 */
class ProjectCursorCodecTest {

  private static final TenantId TENANT = new TenantId(UUID.randomUUID());
  private static final ProjectCursor POSITION =
      new ProjectCursor(Instant.parse("2026-12-24T10:00:00.123456Z"), ProjectId.generate());

  @Test
  void aCursorRoundTripsForItsOrganization() {
    String cursor = ProjectCursorCodec.encode(POSITION, TENANT);

    assertThat(ProjectCursorCodec.decode(cursor, TENANT)).isEqualTo(POSITION);
    assertThat(cursor.length()).isLessThanOrEqualTo(OpaqueCursor.MAX_LENGTH);
  }

  @Test
  void aCursorIssuedForAnotherOrganizationIsRefused() {
    String cursor = ProjectCursorCodec.encode(POSITION, new TenantId(UUID.randomUUID()));

    assertThatThrownBy(() -> ProjectCursorCodec.decode(cursor, TENANT))
        .isInstanceOfSatisfying(
            InvalidProjectCursorException.class,
            refused -> assertThat(refused.code().value()).isEqualTo("project.invalid_cursor"));
  }

  @Test
  void cursorsOfOtherListsEditsAndNoiseAreRefused() {
    String issued = ProjectCursorCodec.encode(POSITION, TENANT);
    String fingerprint = decoded(issued).get(3);
    List<String> refused =
        List.of(
            OpaqueCursor.encode("invitation", List.of("1", UUID.randomUUID().toString())),
            OpaqueCursor.encode(
                "project", List.of("1", "6ba7b810-9dad-11d1-80b4-00c04fd430c8", fingerprint)),
            OpaqueCursor.encode(
                "project", List.of("1", POSITION.id().toString().toUpperCase(), fingerprint)),
            OpaqueCursor.encode("project", List.of("x", POSITION.id().toString(), fingerprint)),
            // Uma hora que o banco não representa.
            OpaqueCursor.encode(
                "project", List.of("-9000000000000000000", POSITION.id().toString(), fingerprint)),
            OpaqueCursor.encode("project", List.of("1", POSITION.id().toString())),
            issued.substring(0, issued.length() - 3),
            "not a cursor");
    for (String cursor : refused) {
      assertThatThrownBy(() -> ProjectCursorCodec.decode(cursor, TENANT))
          .as(cursor)
          .isInstanceOf(InvalidProjectCursorException.class);
    }
  }

  private static List<String> decoded(String cursor) {
    return List.of(
        new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.US_ASCII).split(":"));
  }
}

package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.projects.application.dto.ProjectCursor;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * O cursor da lista de participantes (PRJ-05): vai e volta igual, e um de outro projeto, de outra
 * organização, da lista de projetos ou editado é recusado com {@code project.invalid_cursor}.
 */
class ProjectMemberCursorCodecTest {

  private static final TenantId TENANT = new TenantId(UUID.randomUUID());
  private static final ProjectId PROJECT = ProjectId.generate();
  private static final IdentityId LAST = new IdentityId(UUID.randomUUID());

  @Test
  void aCursorRoundTripsForItsOwnList() {
    String cursor = ProjectMemberCursorCodec.encode(LAST, TENANT, PROJECT);

    assertThat(ProjectMemberCursorCodec.decode(cursor, TENANT, PROJECT)).isEqualTo(LAST);
    assertThat(cursor).doesNotContain(LAST.toString()).hasSizeLessThanOrEqualTo(128);
  }

  @Test
  void aCursorOfAnotherListIsRefused() {
    String cursor = ProjectMemberCursorCodec.encode(LAST, TENANT, PROJECT);
    String projectListCursor =
        ProjectCursorCodec.encode(
            new ProjectCursor(Instant.parse("2026-12-25T12:00:00Z"), PROJECT), TENANT);

    assertThatThrownBy(() -> ProjectMemberCursorCodec.decode(cursor, TENANT, ProjectId.generate()))
        .isInstanceOf(InvalidProjectCursorException.class);
    assertThatThrownBy(
            () -> ProjectMemberCursorCodec.decode(cursor, new TenantId(UUID.randomUUID()), PROJECT))
        .isInstanceOf(InvalidProjectCursorException.class);
    assertThatThrownBy(() -> ProjectMemberCursorCodec.decode(projectListCursor, TENANT, PROJECT))
        .isInstanceOf(InvalidProjectCursorException.class);
    assertThatThrownBy(() -> ProjectMemberCursorCodec.decode(cursor + "x", TENANT, PROJECT))
        .isInstanceOf(InvalidProjectCursorException.class);
  }
}

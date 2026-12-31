package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditCursor;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectCursor;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.adapter.inbound.web.CursorScope;
import com.guilhermedosantoss.nexus.shared.adapter.inbound.web.OpaqueCursor;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * O cursor do histórico de um projeto (PRJ-06): vai e volta sem perder o microssegundo, e o de
 * outro projeto, de outra organização, de outra lista ou alterado é recusado com {@code
 * project.invalid_cursor}.
 */
class ProjectHistoryCursorCodecTest {

  private static final TenantId TENANT = new TenantId(UUID.randomUUID());
  private static final ProjectId PROJECT = ProjectId.generate();
  private static final AuditCursor LAST =
      new AuditCursor(Instant.parse("2026-12-31T12:00:00.123456Z"), UUID.randomUUID());

  @Test
  void aCursorRoundTripsForItsOwnProject() {
    String cursor = ProjectHistoryCursorCodec.encode(LAST, TENANT, PROJECT);

    assertThat(ProjectHistoryCursorCodec.decode(cursor, TENANT, PROJECT)).isEqualTo(LAST);
    assertThat(cursor).doesNotContain(LAST.id().toString(), PROJECT.toString(), TENANT.toString());
  }

  @Test
  void aCursorOfAnotherListIsRefused() {
    String cursor = ProjectHistoryCursorCodec.encode(LAST, TENANT, PROJECT);

    assertRefused(cursor, TENANT, ProjectId.generate());
    assertRefused(cursor, new TenantId(UUID.randomUUID()), PROJECT);
    assertRefused(cursor + "x", TENANT, PROJECT);
    assertRefused(
        ProjectCursorCodec.encode(new ProjectCursor(LAST.occurredAt(), PROJECT), TENANT),
        TENANT,
        PROJECT);
    assertRefused(
        ProjectMemberCursorCodec.encode(new IdentityId(UUID.randomUUID()), TENANT, PROJECT),
        TENANT,
        PROJECT);
  }

  /** A impressão digital certa não basta: a posição também precisa ser uma hora e um evento. */
  @Test
  void aPositionThatIsNotOneIsRefused() {
    String scope = CursorScope.fingerprint(TENANT.toString(), PROJECT.toString());
    String event = LAST.id().toString();

    for (List<String> fields :
        List.of(
            List.of("ontem", event, scope),
            List.of("-9000000000000000000", event, scope),
            List.of("1798718400000000", "nao-e-uuid", scope))) {
      assertRefused(OpaqueCursor.encode("project-history", fields), TENANT, PROJECT);
    }
  }

  private static void assertRefused(String cursor, TenantId tenant, ProjectId project) {
    assertThatThrownBy(() -> ProjectHistoryCursorCodec.decode(cursor, tenant, project))
        .isInstanceOf(InvalidProjectCursorException.class);
  }
}

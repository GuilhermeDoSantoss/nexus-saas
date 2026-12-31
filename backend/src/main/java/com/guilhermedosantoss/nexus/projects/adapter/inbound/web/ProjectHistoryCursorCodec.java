package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditCursor;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.adapter.inbound.web.ClientInstant;
import com.guilhermedosantoss.nexus.shared.adapter.inbound.web.CursorScope;
import com.guilhermedosantoss.nexus.shared.adapter.inbound.web.OpaqueCursor;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.List;
import java.util.UUID;

/**
 * O cursor opaco do histórico de um projeto (PRJ-06, {@code API-02}): a hora do último evento
 * mostrado ({@link ClientInstant}), o identificador dele e a impressão digital da organização e do
 * projeto. Tipo {@code project-history}.
 *
 * <p>A impressão digital ({@link CursorScope}) faz o cursor de outro projeto, ou de outra
 * organização, falhar com {@code 400 project.invalid_cursor} em vez de posicionar em silêncio este
 * histórico. O tipo próprio recusa também um cursor da trilha geral, que anda no sentido contrário.
 */
final class ProjectHistoryCursorCodec {

  private static final String KIND = "project-history";

  private ProjectHistoryCursorCodec() {}

  static String encode(AuditCursor cursor, TenantId tenantId, ProjectId projectId) {
    return OpaqueCursor.encode(
        KIND,
        List.of(
            ClientInstant.toMicros(cursor.occurredAt()),
            cursor.id().toString(),
            fingerprint(tenantId, projectId)));
  }

  /**
   * @throws InvalidProjectCursorException quando o cursor não é deste projeto ou não guarda uma
   *     posição
   */
  static AuditCursor decode(String cursor, TenantId tenantId, ProjectId projectId) {
    List<String> fields =
        OpaqueCursor.decode(cursor, KIND, 3).orElseThrow(InvalidProjectCursorException::new);
    if (!fields.get(2).equals(fingerprint(tenantId, projectId))) {
      throw new InvalidProjectCursorException();
    }
    try {
      return new AuditCursor(
          ClientInstant.ofMicros(fields.get(0)).orElseThrow(InvalidProjectCursorException::new),
          UUID.fromString(fields.get(1)));
    } catch (IllegalArgumentException notAnIdentifier) {
      throw new InvalidProjectCursorException();
    }
  }

  private static String fingerprint(TenantId tenantId, ProjectId projectId) {
    return CursorScope.fingerprint(tenantId.toString(), projectId.toString());
  }
}

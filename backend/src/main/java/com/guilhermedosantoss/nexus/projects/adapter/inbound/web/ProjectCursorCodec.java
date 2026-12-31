package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import com.guilhermedosantoss.nexus.projects.application.dto.ProjectCursor;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.adapter.inbound.web.ClientInstant;
import com.guilhermedosantoss.nexus.shared.adapter.inbound.web.CursorScope;
import com.guilhermedosantoss.nexus.shared.adapter.inbound.web.OpaqueCursor;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.List;

/**
 * O cursor opaco da lista de projetos (PRJ-02, {@code API-02}): a hora de criação ({@link
 * ClientInstant}), o identificador do último projeto mostrado e a impressão digital da organização
 * para a qual foi emitido. Tipo {@code project}.
 *
 * <p><b>Por que a organização.</b> O FR-API-04 pede que o cursor de outra organização seja recusado
 * com {@code 400} ({@link CursorScope}).
 *
 * <p>O cursor não nomeia leitor, papel nem escopo: o escopo é decidido de novo em cada página,
 * então um cursor passado a outro membro da mesma organização só posiciona a lista desse membro.
 */
final class ProjectCursorCodec {

  private static final String KIND = "project";

  private ProjectCursorCodec() {}

  static String encode(ProjectCursor cursor, TenantId tenantId) {
    return OpaqueCursor.encode(
        KIND,
        List.of(
            ClientInstant.toMicros(cursor.createdAt()),
            cursor.id().toString(),
            fingerprint(tenantId)));
  }

  /**
   * @throws InvalidProjectCursorException quando o cursor não é de {@code tenantId} ou não guarda
   *     uma posição
   */
  static ProjectCursor decode(String cursor, TenantId tenantId) {
    List<String> fields =
        OpaqueCursor.decode(cursor, KIND, 3).orElseThrow(InvalidProjectCursorException::new);
    if (!fields.get(2).equals(fingerprint(tenantId))) {
      throw new InvalidProjectCursorException();
    }
    return new ProjectCursor(
        ClientInstant.ofMicros(fields.get(0)).orElseThrow(InvalidProjectCursorException::new),
        ProjectId.parse(fields.get(1)).orElseThrow(InvalidProjectCursorException::new));
  }

  private static String fingerprint(TenantId tenantId) {
    return CursorScope.fingerprint(tenantId.toString());
  }
}

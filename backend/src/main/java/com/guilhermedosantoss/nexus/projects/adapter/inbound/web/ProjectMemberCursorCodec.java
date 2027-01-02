package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.adapter.inbound.web.CursorScope;
import com.guilhermedosantoss.nexus.shared.adapter.inbound.web.OpaqueCursor;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.InvalidIdentityIdException;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.List;
import java.util.Optional;

/**
 * O cursor opaco da lista de participantes de um projeto (PRJ-05, {@code API-02}): a última
 * identidade mostrada e uma impressão digital da organização e do projeto para os quais foi
 * emitido. O tipo é {@code project-member}.
 *
 * <p>A impressão digital ({@link CursorScope}) faz um cursor da lista de outro projeto, ou de outra
 * organização, falhar com {@code 400 project.invalid_cursor}, em vez de posicionar esta lista em
 * silêncio.
 */
final class ProjectMemberCursorCodec {

  private static final String KIND = "project-member";

  private ProjectMemberCursorCodec() {}

  static String encode(IdentityId last, TenantId tenantId, ProjectId projectId) {
    return OpaqueCursor.encode(KIND, List.of(last.toString(), fingerprint(tenantId, projectId)));
  }

  /**
   * @throws InvalidProjectCursorException para tudo o que esta API não emitiu para este projeto
   */
  static IdentityId decode(String cursor, TenantId tenantId, ProjectId projectId) {
    List<String> fields =
        OpaqueCursor.decode(cursor, KIND, 2).orElseThrow(InvalidProjectCursorException::new);
    if (!fields.get(1).equals(fingerprint(tenantId, projectId))) {
      throw new InvalidProjectCursorException();
    }
    return ProjectMemberPaths.identity(fields.get(0))
        .orElseThrow(InvalidProjectCursorException::new);
  }

  private static String fingerprint(TenantId tenantId, ProjectId projectId) {
    return CursorScope.fingerprint(tenantId.toString(), projectId.toString());
  }

  // Fica aqui para o codec e as rotas terem uma regra só de leitura de identidades.
  static final class ProjectMemberPaths {
    private ProjectMemberPaths() {}

    static Optional<IdentityId> identity(String text) {
      try {
        return Optional.of(IdentityId.parse(text));
      } catch (InvalidIdentityIdException notAnIdentity) {
        return Optional.empty();
      }
    }
  }
}

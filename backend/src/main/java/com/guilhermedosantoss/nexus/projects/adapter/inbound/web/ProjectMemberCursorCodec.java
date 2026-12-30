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
 * The opaque cursor of a project's member list (PRJ-05, {@code API-02}): the last identity shown
 * and a fingerprint of the organization and project it was issued for. Kind {@code project-member}.
 *
 * <p>The fingerprint ({@link CursorScope}) makes a cursor of another project's list, or of another
 * organization, fail with {@code 400 project.invalid_cursor} instead of silently positioning this
 * list.
 */
final class ProjectMemberCursorCodec {

  private static final String KIND = "project-member";

  private ProjectMemberCursorCodec() {}

  static String encode(IdentityId last, TenantId tenantId, ProjectId projectId) {
    return OpaqueCursor.encode(KIND, List.of(last.toString(), fingerprint(tenantId, projectId)));
  }

  /**
   * @throws InvalidProjectCursorException for anything this API did not issue for this project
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

  // Kept here so the codec and the routes share one parsing rule for identities.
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

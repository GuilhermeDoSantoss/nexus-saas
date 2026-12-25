package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.adapter.inbound.web.OpaqueCursor;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.InvalidIdentityIdException;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

/**
 * The opaque cursor of a project's member list (PRJ-05, {@code API-02}): the last identity shown
 * and a fingerprint of the organization and project it was issued for. Kind {@code project-member}.
 *
 * <p>The fingerprint (first 64 bits of the SHA-256 of "tenant/project") makes a cursor of another
 * project's list, or of another organization, fail with {@code 400 project.invalid_cursor} instead
 * of silently positioning this list. It isolates nothing (Row-Level Security does) and grants
 * nothing.
 */
final class ProjectMemberCursorCodec {

  private static final String KIND = "project-member";
  private static final int FINGERPRINT_BYTES = 8;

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
    try {
      byte[] digest =
          MessageDigest.getInstance("SHA-256")
              .digest((tenantId + "/" + projectId).getBytes(StandardCharsets.US_ASCII));
      return HexFormat.of().formatHex(digest, 0, FINGERPRINT_BYTES);
    } catch (NoSuchAlgorithmException unavailable) {
      // Every Java platform must provide SHA-256; its absence is a broken runtime.
      throw new IllegalStateException("SHA-256 is unavailable", unavailable);
    }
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

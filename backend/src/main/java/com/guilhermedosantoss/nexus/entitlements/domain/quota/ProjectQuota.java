package com.guilhermedosantoss.nexus.entitlements.domain.quota;

/**
 * Active projects of an organization against the limit of its plan in force.
 *
 * <p>The rule is "fewer than the limit leaves room for one more": with a limit of 5, the sixth
 * creation is refused. An organization above its limit (a PRO period that ended with more active
 * projects than FREE allows) is refused the same way; nothing it has is touched (FR-ENT-07).
 *
 * @param activeProjects active projects now, as read under the reservation lock
 * @param limit the active project limit of the plan in force
 */
public record ProjectQuota(int activeProjects, int limit) {

  public ProjectQuota {
    if (activeProjects < 0) {
      throw new IllegalArgumentException("Active projects are never negative");
    }
    if (limit <= 0) {
      throw new IllegalArgumentException("A plan must allow at least one active project");
    }
  }

  /**
   * Proceeds only if one more active project fits.
   *
   * @throws ProjectQuotaExceededException if the organization is at or above its limit
   */
  public void requireRoomForOneMore() {
    if (activeProjects >= limit) {
      throw new ProjectQuotaExceededException();
    }
  }
}

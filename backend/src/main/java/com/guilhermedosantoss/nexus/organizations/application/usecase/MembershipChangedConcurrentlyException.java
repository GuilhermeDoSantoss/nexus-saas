package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * The caller's own role in the organization changed between the start of the request and the moment
 * its change was locked ({@code ACC-02}).
 *
 * <p>The request was authorized with the role resolved when it arrived; another administrator
 * changed that role before this one could act. Proceeding would decide on a role the caller no
 * longer has, so nothing is changed. Sending the request again resolves the current role and the
 * permission matrix decides with it.
 */
public final class MembershipChangedConcurrentlyException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Stable code of this failure; part of the public API contract. */
  public static final ErrorCode CODE = ErrorCode.of("organization.membership_changed_concurrently");

  MembershipChangedConcurrentlyException() {
    super(
        CODE,
        ErrorCategory.CONFLICT,
        "Your role in this organization changed while the request was processed; send it again.");
  }
}

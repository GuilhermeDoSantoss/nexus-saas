package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * The person named has no membership, active or revoked, in this organization ({@code ACC-02}).
 *
 * <p>Answered only to a member whose role may administer members: any other role is refused with
 * {@code 403} first, so this answer is never a way to probe who exists. A person who belongs to
 * another organization only is indistinguishable from one who does not exist: Row-Level Security
 * hides the other organization's rows from the query itself.
 */
public final class MemberNotFoundException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Stable code of this failure; part of the public API contract. */
  public static final ErrorCode CODE = ErrorCode.of("organization.member_not_found");

  MemberNotFoundException() {
    super(CODE, ErrorCategory.NOT_FOUND, "The organization has no such member.");
  }
}

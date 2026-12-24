package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import java.util.Objects;

/** List the invitations of the organization of {@code access}, newest first ({@code GOV-29}). */
public record ListInvitationsQuery(TenantAccess access, PageRequest<InvitationCursor> page) {

  public ListInvitationsQuery {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(page, "page");
  }
}

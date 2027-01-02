package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import java.util.Objects;

/**
 * Listar os convites da organização de {@code access}, do mais recente ao mais antigo ({@code
 * GOV-29}).
 */
public record ListInvitationsQuery(TenantAccess access, PageRequest<InvitationCursor> page) {

  public ListInvitationsQuery {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(page, "page");
  }
}

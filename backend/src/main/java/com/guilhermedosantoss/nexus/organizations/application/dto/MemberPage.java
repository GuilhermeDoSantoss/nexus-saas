package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * One page of the administrative member list ({@code ACC-02}).
 *
 * @param members the members of this page, in identity order
 * @param continueAfter where the next page starts, or empty when this is the last page
 */
public record MemberPage(List<MemberSummary> members, Optional<IdentityId> continueAfter) {

  /** Freezes the list. */
  public MemberPage {
    members = List.copyOf(Objects.requireNonNull(members, "members"));
    Objects.requireNonNull(continueAfter, "continueAfter");
  }
}

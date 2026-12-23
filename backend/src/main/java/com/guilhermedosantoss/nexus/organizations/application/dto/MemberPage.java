package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * One page of the administrative member list ({@code ACC-02}).
 *
 * <p>Display names ({@code GOV-27}) come for active members that have one; a removed member has
 * none here, because the restricted read answers only for active members of the organization.
 *
 * @param members the members of this page, in identity order
 * @param displayNames the display names of those of them that are active and have one
 * @param continueAfter where the next page starts, or empty when this is the last page
 */
public record MemberPage(
    List<MemberSummary> members,
    Map<IdentityId, String> displayNames,
    Optional<IdentityId> continueAfter) {

  /** Freezes the list and the names. */
  public MemberPage {
    members = List.copyOf(Objects.requireNonNull(members, "members"));
    displayNames = Map.copyOf(Objects.requireNonNull(displayNames, "displayNames"));
    Objects.requireNonNull(continueAfter, "continueAfter");
  }

  /** The display name of {@code member}, if it has one. */
  public Optional<String> displayNameOf(IdentityId member) {
    return Optional.ofNullable(displayNames.get(member));
  }
}

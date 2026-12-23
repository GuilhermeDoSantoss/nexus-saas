package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * One page of the collaboration view ({@code ACC-02}, {@code GOV-25} A): the people with an active
 * membership, by public identifier only.
 *
 * <p>A separate type from {@link MemberPage} on purpose: the collaboration view is what a MEMBER
 * receives, and it must not be able to grow role, status or dates by reusing the administrative
 * type. Each person comes with the display name the decision mentions ({@code GOV-27}), when the
 * identity provider gave one.
 *
 * @param collaborators the active members of this page, in identity order
 * @param displayNames the display names of those of them that have one
 * @param continueAfter where the next page starts, or empty when this is the last page
 */
public record CollaboratorPage(
    List<IdentityId> collaborators,
    Map<IdentityId, String> displayNames,
    Optional<IdentityId> continueAfter) {

  /** Freezes the list and the names. */
  public CollaboratorPage {
    collaborators = List.copyOf(Objects.requireNonNull(collaborators, "collaborators"));
    displayNames = Map.copyOf(Objects.requireNonNull(displayNames, "displayNames"));
    Objects.requireNonNull(continueAfter, "continueAfter");
  }

  /** The display name of {@code collaborator}, if it has one. */
  public Optional<String> displayNameOf(IdentityId collaborator) {
    return Optional.ofNullable(displayNames.get(collaborator));
  }
}

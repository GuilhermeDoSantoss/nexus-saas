package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import com.guilhermedosantoss.nexus.organizations.application.dto.CollaboratorPage;
import java.util.List;

/**
 * A page of the collaboration view.
 *
 * @param items the active members, in a stable order
 * @param nextCursor what to send as {@code cursor} for the next page; {@code null} on the last page
 */
public record CollaboratorPageResponse(List<CollaboratorResponse> items, String nextCursor) {

  static CollaboratorPageResponse of(CollaboratorPage page) {
    return new CollaboratorPageResponse(
        page.collaborators().stream()
            .map(identity ->
                new CollaboratorResponse(
                    identity.toString(), page.displayNameOf(identity).orElse(null)))
            .toList(),
        page.continueAfter().map(MemberCursor::encodeCollaborator).orElse(null));
  }
}

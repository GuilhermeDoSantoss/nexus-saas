package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import com.guilhermedosantoss.nexus.organizations.application.dto.InvitationPage;
import java.util.List;

/** One page of invitations, newest first, and the cursor of the next page or {@code null}. */
public record InvitationPageResponse(List<InvitationResponse> items, String nextCursor) {

  static InvitationPageResponse of(InvitationPage page) {
    return new InvitationPageResponse(
        page.invitations().stream()
            .map(invitation -> InvitationResponse.of(invitation, page.statusOf(invitation)))
            .toList(),
        page.continueAfter().map(InvitationCursorCodec::encode).orElse(null));
  }
}

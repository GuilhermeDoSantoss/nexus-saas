package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import com.guilhermedosantoss.nexus.organizations.application.dto.MemberPage;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipStatus;
import java.util.List;

/**
 * A page of the administrative member list.
 *
 * @param items the members, in a stable order
 * @param nextCursor what to send as {@code cursor} for the next page; {@code null} on the last page
 */
public record MemberPageResponse(List<MemberResponse> items, String nextCursor) {

  static MemberPageResponse of(MembershipStatus status, MemberPage page) {
    return new MemberPageResponse(
        page.members().stream()
            .map(member ->
                MemberResponse.of(member, page.displayNameOf(member.identityId()).orElse(null)))
            .toList(),
        page.continueAfter().map(last -> MemberCursor.encodeMember(status, last)).orElse(null));
  }
}

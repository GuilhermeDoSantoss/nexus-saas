package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import com.guilhermedosantoss.nexus.organizations.application.dto.MemberPage;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipStatus;
import java.util.List;

/**
 * Uma página da lista administrativa de membros.
 *
 * @param items os membros, em ordem estável
 * @param nextCursor o que enviar como {@code cursor} para a próxima página; {@code null} na última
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

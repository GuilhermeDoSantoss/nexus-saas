package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import com.guilhermedosantoss.nexus.organizations.application.dto.ChangedMember;

/** O membro depois de uma mudança de papel: o identificador e o papel que ele tem agora. */
public record ChangedMemberResponse(String identityId, String role) {

  static ChangedMemberResponse of(ChangedMember member) {
    return new ChangedMemberResponse(member.identityId().toString(), member.role().name());
  }
}

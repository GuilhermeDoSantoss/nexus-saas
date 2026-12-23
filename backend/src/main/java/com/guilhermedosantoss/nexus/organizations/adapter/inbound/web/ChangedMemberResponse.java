package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import com.guilhermedosantoss.nexus.organizations.application.dto.ChangedMember;

/** The member after a role change: identifier and the role now held. */
public record ChangedMemberResponse(String identityId, String role) {

  static ChangedMemberResponse of(ChangedMember member) {
    return new ChangedMemberResponse(member.identityId().toString(), member.role().name());
  }
}

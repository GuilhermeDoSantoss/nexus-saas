package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Body of an invitation: the recipient's address and the role they get on acceptance. Sizes are a
 * first bound against oversized input; the address and the role are validated by the domain.
 */
public record CreateInvitationRequest(
    @NotNull @Size(max = 320) String email, @NotNull @Size(max = 16) String role) {}

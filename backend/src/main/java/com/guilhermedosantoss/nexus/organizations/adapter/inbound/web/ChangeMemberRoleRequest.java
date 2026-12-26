package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Body of a role change: the role requested, by name. Unknown fields are ignored and change
 * nothing; the member and the organization come from the route and the session.
 *
 * @param role one of OWNER, ADMIN, MANAGER, MEMBER or VIEWER
 */
public record ChangeMemberRoleRequest(
    @Schema(example = "MANAGER") @NotNull @Size(max = 16) String role) {}

package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Corpo de uma mudança de papel: o papel pedido, pelo nome. Campos desconhecidos são ignorados e
 * não mudam nada; o membro e a organização vêm da rota e da sessão.
 *
 * @param role um entre OWNER, ADMIN, MANAGER, MEMBER e VIEWER
 */
public record ChangeMemberRoleRequest(
    @Schema(example = "MANAGER") @NotNull @Size(max = 16) String role) {}

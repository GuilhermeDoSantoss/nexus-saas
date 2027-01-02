package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Corpo de um convite: o endereço do destinatário e o papel que ele recebe ao aceitar. Os tamanhos
 * são um primeiro limite contra uma entrada grande demais; o endereço e o papel são validados pelo
 * domínio.
 */
public record CreateInvitationRequest(
    @Schema(example = "carla.dias@example.com") @NotNull @Size(max = 320) String email,
    @Schema(example = "MEMBER") @NotNull @Size(max = 16) String role) {}

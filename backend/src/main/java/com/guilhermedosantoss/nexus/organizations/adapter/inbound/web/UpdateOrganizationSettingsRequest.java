package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Corpo de uma mudança de configurações da organização: o novo nome de exibição. O domínio o
 * normaliza e valida ({@code organization.invalid_name}); o limite de tamanho daqui só barra uma
 * entrada grande demais antes de ela chegar ao domínio. Qualquer outro campo (slug, situação,
 * plano, identificador) é ignorado e não muda nada.
 *
 * @param name o nome de exibição pedido
 */
public record UpdateOrganizationSettingsRequest(
    @Schema(example = "Estúdio Aurora Design") @NotNull @Size(max = 600) String name) {}

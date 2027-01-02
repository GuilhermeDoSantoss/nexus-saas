package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Corpo de {@code POST /app/api/v1/organizations}.
 *
 * <p>O Bean Validation confere a presença e um limite superior de tamanho, para um corpo grande
 * demais ser recusado antes de qualquer normalização. As regras de conteúdo (caracteres, formato do
 * slug, normalização) são do domínio ({@code OrganizationName}, {@code OrganizationSlug}) e não se
 * repetem aqui. Nenhum outro campo é aceito: o dono, o plano e o identificador nunca são escolha do
 * cliente, e propriedades desconhecidas são ignoradas, em vez de ganharem confiança.
 *
 * @param name nome de exibição, de 1 a 150 caracteres depois da normalização
 * @param slug endereço único, de 3 a 63 letras minúsculas, algarismos e hífens isolados
 */
public record CreateOrganizationRequest(
    @Schema(example = "Estúdio Aurora") @NotNull @Size(max = 600) String name,
    @Schema(example = "estudio-aurora") @NotNull @Size(max = 200) String slug) {}

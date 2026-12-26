package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code POST /app/api/v1/organizations}.
 *
 * <p>Bean Validation checks presence and an upper bound on size, so an oversized body is refused
 * before any normalization runs. The content rules (characters, slug format, normalization) are the
 * domain's ({@code OrganizationName}, {@code OrganizationSlug}) and are not duplicated here. No
 * other field is accepted: the owner, the plan and the identifier are never the client's to choose,
 * and unknown properties are ignored rather than trusted.
 *
 * @param name display name, 1 to 150 characters after normalization
 * @param slug unique address, 3 to 63 lower-case letters, digits and single hyphens
 */
public record CreateOrganizationRequest(
    @Schema(example = "Estúdio Aurora") @NotNull @Size(max = 600) String name,
    @Schema(example = "estudio-aurora") @NotNull @Size(max = 200) String slug) {}

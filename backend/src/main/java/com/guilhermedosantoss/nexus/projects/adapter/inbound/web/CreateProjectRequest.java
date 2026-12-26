package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Body of a project creation: only what a member chooses. The organization comes from the route and
 * the tenant resolver, the creator from the session, and identifier, status, version, quota and
 * plan from the server; unknown properties are ignored rather than trusted.
 *
 * <p>The sizes here only bound the input read: the domain applies the real rules after
 * normalization (1 to 150 characters for the name, at most 2000 for the description).
 *
 * @param name the requested name
 * @param description the requested description, or {@code null} for none
 */
public record CreateProjectRequest(
    @Schema(example = "Lançamento do site") @NotNull @Size(max = 600) String name,
    @Schema(example = "Nova versão do site institucional") @Size(max = 8000) String description) {}

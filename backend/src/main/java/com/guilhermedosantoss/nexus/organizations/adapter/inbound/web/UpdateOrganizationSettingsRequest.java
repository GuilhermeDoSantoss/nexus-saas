package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Body of an organization settings change: the new display name. The domain normalizes and
 * validates it ({@code organization.invalid_name}); the size bound here only stops oversized input
 * before it reaches the domain. Any other field (slug, status, plan, identifier) is ignored and
 * changes nothing.
 *
 * @param name the requested display name
 */
public record UpdateOrganizationSettingsRequest(@NotNull @Size(max = 600) String name) {}

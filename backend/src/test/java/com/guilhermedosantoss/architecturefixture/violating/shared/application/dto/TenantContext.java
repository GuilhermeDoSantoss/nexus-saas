package com.guilhermedosantoss.architecturefixture.violating.shared.application.dto;

/** Stand-in for the shared tenant context, so the rule about who may create it can be tested. */
public record TenantContext(String tenantId) {}

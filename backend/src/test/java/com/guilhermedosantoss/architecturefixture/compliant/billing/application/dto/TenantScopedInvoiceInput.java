package com.guilhermedosantoss.architecturefixture.compliant.billing.application.dto;

import com.guilhermedosantoss.architecturefixture.compliant.shared.application.dto.TenantContext;

/** A business module may carry a tenant context it received; it only may not create one. */
public record TenantScopedInvoiceInput(TenantContext context, String number) {}

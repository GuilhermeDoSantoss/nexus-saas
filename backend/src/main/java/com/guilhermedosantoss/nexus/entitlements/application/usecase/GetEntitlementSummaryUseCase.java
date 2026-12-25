package com.guilhermedosantoss.nexus.entitlements.application.usecase;

import com.guilhermedosantoss.nexus.entitlements.application.dto.EntitlementSummary;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * The plan in force, its limits, the usage and whether the organization is over its plan
 * (UC-ENT-01, ENT-05, FR-ENT-05), for any member ({@code PLAN_READ_USAGE}). One use case serves
 * both reads the blueprint names, {@code usage} and {@code subscription}, so the two can never
 * disagree.
 */
public interface GetEntitlementSummaryUseCase extends UseCase<TenantAccess, EntitlementSummary> {}

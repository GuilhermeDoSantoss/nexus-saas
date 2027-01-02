package com.guilhermedosantoss.nexus.entitlements.application.usecase;

import com.guilhermedosantoss.nexus.entitlements.application.dto.EntitlementSummary;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * O plano em vigor, os limites dele, o consumo e se a organização está acima do plano (UC-ENT-01,
 * ENT-05, FR-ENT-05), para qualquer membro ({@code PLAN_READ_USAGE}). Um caso de uso só atende às
 * duas leituras que o blueprint nomeia, {@code usage} e {@code subscription}, então elas nunca
 * podem discordar.
 */
public interface GetEntitlementSummaryUseCase extends UseCase<TenantAccess, EntitlementSummary> {}

package com.guilhermedosantoss.nexus.entitlements.application.usecase;

import com.guilhermedosantoss.nexus.shared.application.usecase.NullaryUseCase;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.List;

/**
 * Quais organizações têm um período pago que terminou e ainda não está na trilha de auditoria delas
 * ({@code PAY-06}). Só as encontra: {@link RecordPlanExpirationUseCase} é que decide o que falta
 * registrar.
 *
 * <p>É da rotina da própria plataforma. Responde sobre várias organizações, então nenhuma
 * requisição chega a ele.
 */
public interface FindExpiredPlansUseCase extends NullaryUseCase<List<TenantId>> {}

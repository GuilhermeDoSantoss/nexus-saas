package com.guilhermedosantoss.nexus.entitlements.application.usecase;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.usecase.UnitUseCase;

/**
 * Devolve à organização uma vaga de projeto ativo (PRJ-04, FR-PRJ-07): o contador desce exatamente
 * um, na transação de tenant de quem chama, então a vaga volta se, e somente se, a mudança que a
 * liberou for confirmada.
 *
 * <p>É o único jeito de outro módulo devolver quota. É chamado depois de {@link
 * LockProjectQuotaUseCase}, na mesma transação, e depois de quem chama provar que um projeto ativo
 * deixa de ser. O contador nunca fica abaixo de zero: uma devolução sem nenhum projeto ativo
 * contado é um defeito de consistência e falha, desfazendo a transação inteira.
 *
 * @throws IllegalStateException se o contador não existe ou já está em zero
 */
public interface ReleaseProjectSlotUseCase extends UnitUseCase<TenantContext> {}

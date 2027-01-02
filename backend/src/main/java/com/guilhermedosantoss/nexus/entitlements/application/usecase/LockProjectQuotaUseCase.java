package com.guilhermedosantoss.nexus.entitlements.application.usecase;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.usecase.UnitUseCase;

/**
 * Trava o contador de consumo da organização até o fim da transação de quem chama (PRJ-04,
 * ADR-006), sem alterá-lo: o primeiro passo de toda mudança que pode devolver uma vaga de projeto.
 *
 * <p>Por que é um passo próprio: a ordem global de locks põe {@code usage} antes de {@code
 * projects}, mas só se sabe se uma vaga é devolvida depois de o projeto ser travado e conferido.
 * Então o arquivamento trava primeiro o contador com este caso de uso, depois o projeto, e só então
 * chama {@link ReleaseProjectSlotUseCase}. Participa da transação de tenant de quem chama e nunca
 * abre uma; chamado fora de uma, falha antes de tocar no banco. A espera é limitada; passado o
 * limite, a chamada falha como erro passageiro, nunca como recusa de negócio.
 *
 * @throws IllegalStateException se a organização não tem contador (uma criação defeituosa)
 */
public interface LockProjectQuotaUseCase extends UnitUseCase<TenantContext> {}

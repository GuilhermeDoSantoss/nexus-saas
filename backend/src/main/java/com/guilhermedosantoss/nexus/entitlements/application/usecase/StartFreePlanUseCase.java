package com.guilhermedosantoss.nexus.entitlements.application.usecase;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.usecase.UnitUseCase;

/**
 * Dá a uma organização recém-criada o plano inicial e abre o contador de consumo dela em zero.
 *
 * <p>É publicado para a criação de {@code organizations} (ORG-02), que o chama dentro da própria
 * transação de tenant: o plano e o contador são gravados nela, então existem exatamente quando a
 * organização existe. Chamado fora de uma transação de tenant, abre a própria, o que só os testes
 * fazem.
 */
public interface StartFreePlanUseCase extends UnitUseCase<TenantContext> {}

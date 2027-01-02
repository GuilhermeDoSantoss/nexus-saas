package com.guilhermedosantoss.nexus.entitlements.application.port;

import com.guilhermedosantoss.nexus.entitlements.domain.plan.Plan;
import com.guilhermedosantoss.nexus.entitlements.domain.plan.PlanCode;
import java.util.Optional;

/**
 * Acesso de leitura ao catálogo de planos do produto.
 *
 * <p>O catálogo é global e é informação pública do produto: a implementação o lê sob a exceção
 * nomeada da ADR-014 (a role de runtime pode selecionar as colunas do catálogo em {@code plans}, e
 * nada mais dessa tabela). Nunca grava: o catálogo só muda por migration.
 */
public interface PlanCatalog {

  /** O plano com este código, ou vazio se o catálogo não o tem. */
  Optional<Plan> find(PlanCode code);
}

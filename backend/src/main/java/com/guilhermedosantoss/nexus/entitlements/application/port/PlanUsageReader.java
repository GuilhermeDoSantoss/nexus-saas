package com.guilhermedosantoss.nexus.entitlements.application.port;

import com.guilhermedosantoss.nexus.entitlements.domain.quota.PlanPeriod;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Lê, sem lock nenhum, o que a consulta de plano e consumo precisa (ENT-05): o contador de consumo,
 * todos os períodos de plano com o limite do catálogo e o instante do banco, tudo num comando só,
 * para pertencerem à mesma fotografia. Uma leitura nunca pega o lock da quota: responder quanto
 * está em uso não pode entrar na fila de criações e arquivamentos (a ADR-006 só ordena quem
 * escreve).
 *
 * <p>Roda dentro da transação de tenant só de leitura de {@code tenantId}; chamado fora dela, falha
 * antes de tocar no banco.
 */
public interface PlanUsageReader {

  /**
   * @return a leitura, ou vazio quando a organização não tem contador de consumo (uma criação
   *     defeituosa, que quem chama recusa por segurança)
   */
  Optional<Reading> read(TenantId tenantId);

  /**
   * Uma leitura consistente do estado do plano de uma organização.
   *
   * @param activeProjects o contador de consumo
   * @param periods todos os períodos de plano, inclusive o FREE de base
   * @param readAt o instante do banco no comando que os leu
   */
  record Reading(int activeProjects, List<PlanPeriod> periods, Instant readAt) {

    public Reading {
      periods = List.copyOf(periods);
      Objects.requireNonNull(readAt, "readAt");
    }
  }
}

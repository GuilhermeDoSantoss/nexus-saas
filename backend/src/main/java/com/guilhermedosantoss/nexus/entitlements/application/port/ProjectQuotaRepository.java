package com.guilhermedosantoss.nexus.entitlements.application.port;

import com.guilhermedosantoss.nexus.entitlements.domain.quota.PlanPeriod;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * O que a reserva ou a devolução de uma vaga de projeto lê e grava (ENT-02, PRJ-04, ADR-006): o
 * contador de consumo da organização, sob lock de linha, e os períodos de plano com os limites do
 * catálogo.
 *
 * <p>Todo método roda dentro da transação de tenant de leitura e escrita de {@code tenantId};
 * chamado fora dela, falha antes de tocar no banco. Um lock obtido fora dessa transação terminaria
 * com o comando e não protegeria nada.
 */
public interface ProjectQuotaRepository {

  /**
   * Trava o contador de consumo da organização até o fim da transação atual e o lê. Reservas
   * simultâneas da mesma organização esperam aqui, uma depois da outra; outra organização trava a
   * própria linha e nunca espera por esta. A espera é limitada; passado o limite, a chamada falha
   * como erro passageiro.
   *
   * @return o contador e o relógio do banco lido logo depois de obtido o lock (nunca o começo da
   *     transação, que uma espera longa deixaria para trás), ou vazio se a organização não tem
   *     contador (uma criação defeituosa, que quem chama recusa por segurança)
   */
  Optional<LockedUsage> lockUsage(TenantId tenantId);

  /**
   * Todos os períodos de plano da organização, cada um com o limite de projetos ativos que o
   * catálogo dá ao plano dele. São lidos sem lock: os períodos só mudam depois de o contador ser
   * travado (ADR-006), então uma reserva que está com ele lê períodos que ninguém está alterando.
   */
  List<PlanPeriod> planPeriods(TenantId tenantId);

  /**
   * Avança em um projeto ativo o contador travado. Só é chamado depois de {@link #lockUsage}, na
   * mesma transação.
   *
   * @throws IllegalStateException se nenhum contador foi atualizado
   */
  void addActiveProject(TenantId tenantId);

  /**
   * Tira um projeto ativo do contador travado, nunca abaixo de zero: o piso faz parte do mesmo
   * comando. Só é chamado depois de {@link #lockUsage}, na mesma transação.
   *
   * @return {@code true} se o contador desceu um; {@code false} se ele não existia ou estava em
   *     zero
   */
  boolean removeActiveProject(TenantId tenantId);

  /**
   * O contador travado e o instante em que o plano em vigor é decidido.
   *
   * @param activeProjects projetos ativos, como confirmados por quem tinha o lock antes
   * @param lockedAt o relógio do banco, lido depois de obtido o lock (ENT-04, D1)
   */
  record LockedUsage(int activeProjects, Instant lockedAt) {}
}

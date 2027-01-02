package com.guilhermedosantoss.nexus.entitlements.application.port;

import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;

/**
 * Persistência do contador de consumo de uma organização.
 *
 * <p>Restrita à organização, como {@link SubscriptionRepository}. Esta porta só abre o contador, na
 * criação da organização; reservar e devolver vagas sob lock passam por {@link
 * ProjectQuotaRepository} ({@code ENT-02}).
 */
public interface UsageRepository {

  /** Cria o contador da organização com zero projetos ativos. */
  void open(TenantId tenantId);
}

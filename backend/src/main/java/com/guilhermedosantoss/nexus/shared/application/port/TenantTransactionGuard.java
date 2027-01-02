package com.guilhermedosantoss.nexus.shared.application.port;

import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;

/**
 * Permite a um adaptador de persistência recusar-se a rodar fora da transação da organização que
 * lhe pediram para atender.
 *
 * <p>O Row-Level Security já não devolve nada quando nenhuma organização está ligada, então não é
 * esta guarda que protege os dados. Ela existe para transformar um "zero linhas" silencioso numa
 * falha imediata e diagnosticável: um repositório chamado fora de {@link TenantTransactionRunner},
 * ou com uma organização diferente da que está ligada à transação, é um defeito de quem chama e não
 * pode parecer um resultado vazio.
 *
 * <p>Todo método de repositório restrito a uma organização chama {@link #requireActive(TenantId)}
 * antes do primeiro comando, com a organização que recebeu como argumento.
 */
public interface TenantTransactionGuard {

  /**
   * Confere que a thread que chama está dentro de uma transação aberta por {@link
   * TenantTransactionRunner} exatamente para esta organização. Uma transação só de leitura aberta
   * por {@link IntegrationTransactionRunner} para a mesma organização também atende: ela liga a
   * organização do mesmo jeito, então as leituras da integração reaproveitam os repositórios
   * restritos a uma organização.
   *
   * <p>A conferência é feita em memória e não custa ida ao banco. Quando falha dentro de uma
   * transação ativa, essa transação só pode ser desfeita.
   *
   * @param tenantId organização que quem chama está para ler ou escrever
   * @throws TenantTransactionViolationException se não há transação de tenant ativa ou ela é de
   *     outra organização
   */
  void requireActive(TenantId tenantId);
}

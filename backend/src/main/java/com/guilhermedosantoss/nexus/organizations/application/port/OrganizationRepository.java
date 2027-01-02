package com.guilhermedosantoss.nexus.organizations.application.port;

import com.guilhermedosantoss.nexus.organizations.domain.organization.Organization;
import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationName;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Optional;
import java.util.OptionalLong;

/**
 * Grava e lê organizações ({@code ORG-01}).
 *
 * <p>É restrita à organização: todo método tem de rodar dentro da transação de tenant da
 * organização que nomeia ({@code TenantTransactionRunner}), e uma implementação se recusa a rodar
 * de outro jeito. É assim que uma organização nova é gravada sob o Row-Level Security: a transação
 * é antes ligada ao novo identificador, e a linha só é aceita porque o {@code id} dela é igual ao
 * da organização ligada. Fora de uma transação assim, ou numa ligada a outra, a organização não
 * existe.
 *
 * <p>É pequena de propósito. Não há lista, busca nem exclusão: por desenho, a role de runtime não
 * pode listar organizações. A única mudança é {@link #rename}, a atualização de que as
 * configurações precisam ({@code ORG-03}), sustentada por um privilégio só em {@code (name,
 * version)}; suspender uma organização passa pela rotina de ciclo de vida do banco ({@code
 * ORG-04}), nunca por esta porta.
 */
public interface OrganizationRepository {

  /**
   * Grava uma organização nova.
   *
   * <p>A unicidade do slug é decidida pelo banco na inserção, nunca por uma leitura feita antes:
   * duas requisições simultâneas para o mesmo slug terminam com exatamente uma organização, e a
   * outra recebe a exceção abaixo.
   *
   * @param organization uma organização recém-criada (ativa, versão 0)
   * @throws OrganizationSlugUnavailableException se outra organização já tem o slug
   * @throws IllegalArgumentException se a organização não é nova
   * @throws
   *     com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionViolationException se
   *     não há uma transação de tenant ativa para {@code organization.id()}
   */
  void add(Organization organization);

  /**
   * A organização com este identificador, se ela é a da transação atual.
   *
   * @throws
   *     com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionViolationException se
   *     não há uma transação de tenant ativa para {@code id}
   */
  Optional<Organization> findById(TenantId id);

  /**
   * Grava um nome novo para a organização se, e só se, a versão gravada ainda é {@code
   * expectedVersion} e ela está ativa, avançando a versão em um.
   *
   * <p>A comparação e a gravação são um comando só ({@code update ... where version = :expected}),
   * então duas mudanças simultâneas feitas a partir da mesma versão nunca podem dar certo as duas:
   * a segunda encontra a versão já avançada e não muda nada. Uma comparação feita antes do comando
   * não daria essa garantia (ADR-006).
   *
   * @return a nova versão, ou vazio quando a versão gravada não é {@code expectedVersion} (ou a
   *     organização não está mais ativa): nada foi gravado
   * @throws
   *     com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionViolationException se
   *     não há uma transação de tenant ativa para {@code id}
   */
  OptionalLong rename(TenantId id, OrganizationName name, long expectedVersion);
}

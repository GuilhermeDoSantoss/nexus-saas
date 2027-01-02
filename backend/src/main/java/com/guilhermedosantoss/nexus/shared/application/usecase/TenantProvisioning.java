package com.guilhermedosantoss.nexus.shared.application.usecase;

import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import java.util.function.Function;

/**
 * Roda a criação de uma organização nova numa transação de tenant própria ({@code ORG-02}).
 *
 * <p>O problema que resolve: toda transação de tenant precisa de um {@link TenantContext}, e só o
 * módulo {@code access} cria um, depois de provar uma membership ativa. Quando uma organização é
 * criada, ainda não há membership: o OWNER é escrito nessa mesma transação.
 *
 * <p>Por que não serve para entrar numa organização que já existe: ela <b>não recebe identificador
 * de organização</b>. A implementação gera no servidor um identificador aleatório novo e liga a
 * transação a ele, então as únicas linhas que o trabalho pode ver ou escrever são as de uma
 * organização que ainda não existe; o Row-Level Security recusa qualquer outra coisa. O contexto é
 * entregue a {@code work} para essa única transação e não é devolvido: depois do commit, chega-se à
 * organização como a qualquer outra, pelo {@link TenantAccessResolver} e pela membership de OWNER
 * recém-criada.
 *
 * <p>Quem cria é a {@link AuthenticatedIdentity} da sessão, que só {@code access} pode construir:
 * ninguém consegue criar em nome de outra pessoa.
 */
public interface TenantProvisioning {

  /**
   * Abre uma transação de tenant ligada a um identificador de organização recém-gerado, com {@code
   * creator} como identidade do contexto, e roda {@code work} nela. Confirma se {@code work}
   * retornar e desfaz se ele lançar.
   *
   * @throws
   *     com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionViolationException se
   *     for chamada dentro de outra transação de tenant: uma organização nova nunca é criada como
   *     parte do trabalho de outra
   */
  <T> T inNewTenant(AuthenticatedIdentity creator, Function<TenantContext, T> work);
}

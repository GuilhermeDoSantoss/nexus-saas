package com.guilhermedosantoss.nexus.shared.application.usecase;

import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;

/**
 * Decide se uma identidade autenticada pode agir na organização que uma requisição nomeia, e em
 * qual contexto ({@code ISO-06}).
 *
 * <p>A organização nomeada pela requisição (a rota) é só o pedido de um contexto. Ela só vira um
 * {@link TenantAccess} depois de a implementação confirmar, no banco e no momento da chamada, que a
 * identidade tem uma membership ativa nessa organização e que a organização está ativa. Nada mais é
 * prova: nem um cabeçalho, uma claim de token, um slug, um valor que o navegador guardou ou uma
 * organização resolvida por uma requisição anterior.
 *
 * <p>O contrato vive no núcleo compartilhado para os controllers e os casos de uso de todo módulo
 * poderem chamá-lo; a única implementação está no módulo {@code access}, o único que pode construir
 * um contexto de tenant.
 *
 * <p><strong>Desfechos</strong>
 *
 * <ul>
 *   <li>membership ativa numa organização ativa: o contexto e o papel do membro;
 *   <li>nenhuma membership, uma membership revogada, uma organização que não existe ou uma que é de
 *       outros: {@link TenantNotFoundException}, uma resposta só para todos, para quem chama não
 *       descobrir se existe uma organização a que não pertence;
 *   <li>membership ativa numa organização suspensa: {@link TenantSuspendedException};
 *   <li>o banco não responde: a falha dele segue sem mudança. Ela nunca vira um contexto, nem "não
 *       encontrada", para uma indisponibilidade não ser confundida com uma membership perdida.
 * </ul>
 *
 * <p><strong>Consistência.</strong> Cada chamada lê o estado confirmado daquele momento; nada fica
 * em cache. Uma revogação confirmada antes de uma chamada é respeitada por ela. Uma confirmada
 * depois, com a operação ainda rodando, não a interrompe: a janela dura o que durar a requisição.
 * Uma operação que não possa aceitar essa janela relê a membership dentro da própria transação de
 * tenant.
 */
public interface TenantAccessResolver {

  /**
   * Resolve o contexto de {@code identity} em {@code requestedTenant}.
   *
   * @param identity a pessoa autenticada, vinda da sessão do servidor
   * @param requestedTenant a organização que a rota nomeia; um pedido, não uma prova
   * @return o contexto e o papel, nunca {@code null}
   * @throws TenantNotFoundException se a identidade não tem membership ativa na organização
   * @throws TenantSuspendedException se tem, mas a organização está suspensa
   * @throws NullPointerException se algum argumento for nulo
   */
  TenantAccess resolve(AuthenticatedIdentity identity, TenantId requestedTenant);
}

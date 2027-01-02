package com.guilhermedosantoss.nexus.shared.application.usecase;

import com.guilhermedosantoss.nexus.shared.application.dto.IntegrationAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.ServicePrincipal;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;

/**
 * Decide se um service principal pode agir na organização que uma requisição de integração nomeia
 * ({@code IAM-05}). É o equivalente de {@link TenantAccessResolver} para máquinas.
 *
 * <p>A organização da rota é só um pedido. Ela só vira um {@link IntegrationAccess} depois de a
 * implementação confirmar, no banco e no momento da chamada, que o principal tem um vínculo ativo
 * com essa organização e que a organização está ativa. Uma claim do token que cite uma organização
 * nunca é prova e nunca é lida.
 *
 * <p><strong>Desfechos</strong>
 *
 * <ul>
 *   <li>vínculo ativo com uma organização ativa: o acesso;
 *   <li>nenhum vínculo, um vínculo revogado, um vínculo com outra organização ou uma organização
 *       que não existe: {@link TenantNotFoundException}, uma resposta só para todos, para um
 *       principal não descobrir por tentativa a qual organização pertence;
 *   <li>vínculo ativo com uma organização suspensa: {@link TenantSuspendedException};
 *   <li>o banco não responde: a falha dele segue sem mudança.
 * </ul>
 *
 * <p>O contrato vive no núcleo compartilhado para os controllers de integração de todo módulo
 * poderem declará-lo; a única implementação está em {@code access}.
 */
public interface IntegrationAccessResolver {

  /**
   * Resolve a organização {@code requestedTenant} para {@code principal}.
   *
   * @throws TenantNotFoundException se o principal não tem vínculo ativo com a organização
   * @throws TenantSuspendedException se tem, mas a organização está suspensa
   * @throws NullPointerException se algum argumento for nulo
   */
  IntegrationAccess resolve(ServicePrincipal principal, TenantId requestedTenant);
}

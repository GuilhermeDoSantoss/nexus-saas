package com.guilhermedosantoss.nexus.shared.application.usecase;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;

/**
 * O que o resto do sistema faz, na mesma transação, quando o papel de um membro muda ({@code
 * ACC-02}, TSK-03). {@code organizations} o chama logo depois de gravar o papel novo; {@code
 * projects} o implementa deixando sem responsável as tarefas abertas do membro quando o papel novo
 * não pode mais ter tarefas (um membro rebaixado para VIEWER).
 *
 * <p>O contrato vive em {@code shared} pela mesma razão de {@link MembershipEndedHandler}: {@code
 * projects} já depende de {@code organizations}, e o inverso formaria um ciclo. Ele roda dentro da
 * transação de tenant de escrita de quem chama, com a membership do membro já travada para
 * atualização, e as escritas dele são desfeitas junto com a troca de papel. Uma falha faz a troca
 * falhar.
 */
public interface MembershipRoleChangedHandler {

  /**
   * É chamado uma vez por troca efetiva de papel, depois de o papel novo ser gravado e antes de a
   * transação terminar; nunca numa requisição que deixa o papel como estava.
   *
   * @param context a organização e a identidade que troca o papel (o autor na auditoria)
   * @param member a identidade cujo papel mudou
   * @param previous o papel que tinha
   * @param current o papel que tem agora
   */
  void roleChanged(
      TenantContext context, IdentityId member, TenantRole previous, TenantRole current);
}

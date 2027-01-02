package com.guilhermedosantoss.nexus.shared.application.usecase;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;

/**
 * O que o resto do sistema faz, na mesma transação, quando um membro sai de uma organização ({@code
 * ACC-02}, GOV-05 Q6). {@code organizations} o chama logo depois de revogar a membership; {@code
 * projects} o implementa deixando sem responsável as tarefas do membro e removendo toda
 * participação dele em projetos, para uma membership reativada depois por um novo convite ({@code
 * ACC-04}) começar sem acesso a projeto nenhum.
 *
 * <p>O contrato vive em {@code shared} porque {@code projects} já depende de {@code organizations}:
 * a dependência inversa formaria um ciclo. Ele roda dentro da transação de tenant de escrita de
 * quem chama, com a membership que sai já travada para atualização, e as escritas dele são
 * desfeitas junto com a remoção. Uma falha faz a remoção falhar.
 */
public interface MembershipEndedHandler {

  /**
   * É chamado uma vez por membership revogada, depois de a revogação ser gravada e antes de a
   * transação terminar.
   *
   * @param context a organização e a identidade que faz a remoção (o autor na auditoria)
   * @param member a identidade cuja membership acabou
   */
  void membershipEnded(TenantContext context, IdentityId member);
}

package com.guilhermedosantoss.nexus.shared.application.usecase;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.domain.authorization.AuthorizationDecision;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;

/**
 * Decide se o membro por trás de um acesso resolvido pode fazer uma ação ({@code ACC-01}): é a
 * segunda das três conferências do ADR-005.
 *
 * <p>Posição na requisição: o resolvedor de acesso à organização já provou uma membership ativa
 * numa organização ativa e produziu um {@link TenantAccess}; esta guarda responde a partir do papel
 * desse acesso e da matriz de permissões, negando por padrão; depois o caso de uso roda as regras
 * de negócio na transação de tenant, onde o Row-Level Security ainda limita todo comando. O papel é
 * sempre o lido da membership nesta requisição, nunca um valor do cliente.
 *
 * <p>O contrato vive no núcleo compartilhado para os casos de uso de todo módulo poderem chamá-lo;
 * a única implementação está em {@code access}. Ela não lê nada do banco: o papel já está no
 * acesso, e a matriz é fixa no código.
 *
 * <p>O que ela não decide: invariantes que dependem de outras linhas (nunca deixar uma organização
 * sem OWNER; o responsável por uma tarefa tem de participar do projeto). Essas cabem ao caso de uso
 * que altera os dados, dentro da transação dele.
 */
public interface PermissionGuard {

  /**
   * A decisão sobre {@code permission}, com os fatos que quem chama conferiu sobre o recurso. Serve
   * a quem responde de outro jeito a uma recusa pelo recurso, por exemplo com {@code 404} num
   * projeto que o membro não pode ver.
   *
   * @param access o acesso resolvido do membro; nunca construído a partir de entrada do cliente
   * @param permission a ação
   * @param facts o que o caso de uso conferiu sobre o recurso; {@link ResourceFacts#none()} quando
   *     a ação não se dirige a um recurso em particular
   * @return a decisão, nunca {@code null}
   * @throws NullPointerException se algum argumento for nulo
   */
  AuthorizationDecision decide(TenantAccess access, Permission permission, ResourceFacts facts);

  /**
   * Só segue se {@link #decide} permitir a ação.
   *
   * @throws PermissionDeniedException em qualquer recusa, pelo papel ou pelo recurso
   */
  default void require(TenantAccess access, Permission permission, ResourceFacts facts) {
    if (!decide(access, permission, facts).allowed()) {
      throw new PermissionDeniedException();
    }
  }

  /**
   * A decisão que a matriz dá a um membro com o papel {@code role}, fora de qualquer requisição.
   * Serve para conferir de novo, no momento em que é exercida, uma autoridade concedida antes por
   * outra pessoa: a aceitação de um convite pergunta se quem convidou ainda pode conceder o papel
   * do convite ({@code ACC-04}). Nunca substitui {@link #decide} sobre o acesso de quem chama.
   */
  AuthorizationDecision decideForRole(TenantRole role, Permission permission, ResourceFacts facts);
}

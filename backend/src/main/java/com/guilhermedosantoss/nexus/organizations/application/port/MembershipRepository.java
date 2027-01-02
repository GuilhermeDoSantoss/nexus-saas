package com.guilhermedosantoss.nexus.organizations.application.port;

import com.guilhermedosantoss.nexus.organizations.domain.membership.Membership;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Optional;

/**
 * Grava e lê as memberships de uma organização ({@code ORG-06}).
 *
 * <p>É restrita à organização: todo método roda dentro da transação de tenant da organização que
 * nomeia, e uma implementação se recusa a rodar de outro jeito. O Row-Level Security torna as
 * memberships de qualquer outra organização invisíveis e impossíveis de gravar, então uma
 * membership nunca pode ser criada ou lida em uma organização diferente daquela a que a transação
 * está ligada.
 *
 * <p>Descobrir as organizações de uma pessoa, antes de uma ser escolhida, não é trabalho desta
 * porta: isso atravessa organizações e só é respondido pelas funções de consulta restrita
 * (ADR-013), como {@code lookup.memberships_of_principal}, chamada pelo resolvedor de acesso à
 * organização ({@code ISO-06}).
 *
 * <p><b>Administração de membros ({@code ACC-02}).</b> Uma mudança de papel ou uma remoção antes
 * {@linkplain #lockForAdministration trava} as linhas de que depende e então {@linkplain #update
 * grava} a membership. A lista é de {@link MemberDirectory}, só de leitura. Uma membership nunca é
 * apagada: um membro removido é uma linha revogada, mantida como histórico.
 */
public interface MembershipRepository {

  /**
   * Grava uma membership nova e ativa.
   *
   * <p>A unicidade de (organização, identidade) é decidida pela chave primária na inserção, nunca
   * por uma leitura feita antes: duas concessões simultâneas da mesma membership terminam com
   * exatamente uma linha.
   *
   * @throws MembershipAlreadyExistsException se a identidade já tem uma membership, ativa ou
   *     revogada, nesta organização
   * @throws IllegalArgumentException se a membership não está ativa
   * @throws
   *     com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionViolationException se
   *     não há uma transação de tenant ativa para {@code membership.tenantId()}
   */
  void add(Membership membership);

  /**
   * A membership de {@code identityId} em {@code tenantId}, ativa ou revogada, se houver.
   *
   * @throws
   *     com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionViolationException se
   *     não há uma transação de tenant ativa para {@code tenantId}
   */
  Optional<Membership> find(TenantId tenantId, IdentityId identityId);

  /**
   * Trava, até a transação terminar, todas as memberships de que uma mudança em {@code target}
   * depende e as devolve como confirmadas: os OWNERs ativos da organização, quem age e o alvo.
   *
   * <p><b>Por que todos os OWNERs.</b> A organização tem de manter um OWNER ativo ({@code
   * OwnerContinuity}). Segurar a linha de todo OWNER ativo faz cada mudança que poderia tirar um
   * OWNER esperar pelas outras e ler o resultado confirmado delas quando retoma, então duas
   * mudanças simultâneas nunca podem tirar, as duas, os últimos dois. Uma mudança que não pode
   * tirar um OWNER pega os mesmos locks: um caminho só para toda mudança mantém o raciocínio num
   * lugar só.
   *
   * <p><b>Ordem.</b> As linhas são travadas num comando só, na ordem da identidade, então duas
   * transações que travam linhas de membership para administração podem esperar uma pela outra, mas
   * não formam um ciclo de espera nessas linhas (os locks compartilhados de {@code MembershipLock}
   * pegam as mesmas linhas na mesma ordem). O que vem depois destes locks, na mesma transação,
   * segue a ordem global da ADR-006: linhas de convite (criação, revogação, aceitação, {@code
   * GOV-33}), depois participações e tarefas (o que reage ao fim de uma membership ou à mudança de
   * papel), depois a linha da organização ({@code tenants}: mudança de configurações, aceitação).
   * Todo lock novo pego depois destes tem de seguir essa ordem.
   *
   * <p><b>Espera limitada.</b> A espera por um lock tem limite; passado ele, a operação falha com
   * um erro passageiro, e a transação é desfeita sem nada alterado.
   *
   * @param tenantId a organização; a transação tem de estar ligada a ela
   * @param actor a identidade que faz a mudança
   * @param target o membro alterado
   * @return as linhas travadas, nunca {@code null}
   * @throws
   *     com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionViolationException se
   *     não há uma transação de tenant ativa para {@code tenantId}; numa transação só de leitura, o
   *     próprio banco recusa o lock
   */
  LockedMemberships lockForAdministration(TenantId tenantId, IdentityId actor, IdentityId target);

  /**
   * Grava o papel e a situação de uma membership existente. A organização, a pessoa e a data de
   * criação nunca mudam; é o banco que carimba quando uma membership revogada terminou.
   *
   * <p>Só deve ser chamado com uma membership devolvida por {@link #lockForAdministration} na mesma
   * transação: é o lock que mantém verdadeiras, na hora de gravar, as decisões tomadas sobre ela.
   *
   * @throws IllegalStateException se nenhuma linha foi alterada, o que, depois do lock, só um
   *     defeito pode causar
   * @throws
   *     com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionViolationException se
   *     não há uma transação de tenant ativa para {@code membership.tenantId()}
   */
  void update(Membership membership);
}

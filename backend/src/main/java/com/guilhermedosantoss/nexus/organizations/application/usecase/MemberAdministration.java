package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.port.LockedMemberships;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.domain.membership.Membership;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionDeniedException;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantNotFoundException;
import com.guilhermedosantoss.nexus.shared.domain.authorization.AuthorizationDecision;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.util.Objects;

/**
 * Os passos comuns a toda mudança em um membro ({@code ACC-02}), num lugar só, para a mudança de
 * papel e a remoção não poderem se afastar no que conferem.
 *
 * <p>A mudança das configurações da organização ({@code ORG-03}) reaproveita {@link #lock} com quem
 * chama como alvo: ela só precisa validar de novo quem chama, e fazer isso pelo mesmo comando
 * mantém uma disciplina única de locks sobre as linhas de membership, então um OWNER sendo
 * rebaixado e o mesmo OWNER renomeando a organização entram em fila, em vez de correr um contra o
 * outro.
 *
 * <p><b>A ordem das conferências, e o motivo dela.</b>
 *
 * <ol>
 *   <li>Antes do banco: um papel que nunca pode fazer a ação (MANAGER, MEMBER, VIEWER) é recusado
 *       com {@code 403}. Nada é travado nem lido para eles, e eles não conseguem descobrir,
 *       tentando, se uma pessoa é membro.
 *   <li>Na transação, o lock: as linhas de quem age, do alvo e de todo OWNER ativo, travadas juntas
 *       ({@link MembershipRepository#lockForAdministration}).
 *   <li>Quem age de novo, agora pela linha travada: uma membership revogada nesse meio-tempo
 *       responde {@code 404}, como a próxima requisição responderia; um papel que mudou nesse
 *       meio-tempo é um conflito, porque a requisição foi autorizada com um papel que a pessoa não
 *       tem mais. Daqui em diante, o papel do acesso é o papel do banco, e continua sendo até a
 *       confirmação.
 *   <li>O alvo: ausente é {@code 404}. O papel atual dele, lido sob o lock, é o fato que a matriz
 *       de permissões recebe, nunca um valor da requisição. A própria matriz é chamada por cada
 *       caso de uso, com os fatos da ação dele.
 * </ol>
 */
final class MemberAdministration {

  private final PermissionGuard guard;
  private final MembershipRepository memberships;

  MemberAdministration(PermissionGuard guard, MembershipRepository memberships) {
    this.guard = Objects.requireNonNull(guard, "guard");
    this.memberships = Objects.requireNonNull(memberships, "memberships");
  }

  /**
   * Recusa, antes de qualquer acesso ao banco, um papel que não pode exercer {@code permission}
   * sobre membro nenhum. Um papel permitido só sob condição (ADMIN) passa aqui e é decidido com os
   * fatos lidos sob o lock.
   *
   * @throws PermissionDeniedException se o papel nunca permite a ação
   */
  void requireRoleMayEverAct(TenantAccess access, Permission permission) {
    if (guard.decide(access, permission, ResourceFacts.none())
        == AuthorizationDecision.DENIED_FOR_ROLE) {
      throw new PermissionDeniedException();
    }
  }

  /**
   * Trava aquilo de que uma mudança em {@code target} depende e valida quem age de novo contra a
   * linha travada. Tem de rodar dentro da transação de tenant de escrita de {@code access}.
   *
   * @return as linhas travadas, com quem age ativo e com o papel que está em {@code access}
   * @throws TenantNotFoundException se a membership de quem age foi revogada nesse meio-tempo
   * @throws MembershipChangedConcurrentlyException se o papel de quem age mudou nesse meio-tempo
   * @throws MemberNotFoundException se {@code target} não tem membership na organização
   */
  Locked lock(TenantAccess access, IdentityId target) {
    LockedMemberships locked =
        memberships.lockForAdministration(
            access.context().tenantId(), access.context().identityId(), target);
    Membership actor =
        locked.actor().filter(Membership::grantsAccess).orElseThrow(TenantNotFoundException::new);
    if (MemberRoles.toTenantRole(actor.role()) != access.role()) {
      throw new MembershipChangedConcurrentlyException();
    }
    Membership member = locked.target().orElseThrow(MemberNotFoundException::new);
    return new Locked(locked, member);
  }

  /**
   * As linhas travadas e o membro alvo.
   *
   * @param rows tudo o que foi travado, inclusive os OWNERs ativos
   * @param member a membership do alvo, como travada
   */
  record Locked(LockedMemberships rows, Membership member) {}
}

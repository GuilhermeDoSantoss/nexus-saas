package com.guilhermedosantoss.nexus.organizations.domain.organization;

import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Objects;

/**
 * A raiz do aggregate de uma organização: a empresa cliente e a unidade de isolamento dos dados.
 *
 * <p><b>Identidade.</b> A organização é identificada pelo {@link TenantId} dela. Toda linha da
 * plataforma restrita a uma organização leva esse valor, e o Row-Level Security o compara com a
 * organização ligada à transação, então o identificador da organização e o do tenant têm de ser o
 * mesmo valor: um identificador à parte precisaria de uma correspondência que poderia estar errada.
 *
 * <p><b>Invariantes.</b>
 *
 * <ul>
 *   <li>Nome e slug são sempre válidos (os tipos deles não conseguem guardar outra coisa).
 *   <li>Uma organização nova está {@link OrganizationStatus#ACTIVE} na versão 0.
 *   <li>A situação só muda por {@link #suspend()} e {@link #reactivate()}, e só entre situações
 *       diferentes: suspender uma organização suspensa é um conflito, e não um sucesso sem efeito,
 *       para um comando duplicado ficar visível em vez de dar certo em silêncio.
 *   <li>A versão é o marcador de concorrência otimista da linha gravada. Nunca diminui; quem a
 *       avança é o banco, quando uma mudança é gravada, nunca o domínio, então o valor sempre diz
 *       de qual linha gravada este objeto foi lido.
 *   <li>O slug nunca muda. Renomeá-lo quebraria links e referências guardadas fora da plataforma;
 *       se o produto um dia precisar disso, é uma decisão à parte.
 *   <li>O nome é a única configuração ({@code ORG-03}, FR-ORG-06): {@link #rename} o muda, e só
 *       enquanto a organização está ativa; uma organização suspensa não muda nada até ser reativada
 *       ({@code GOV-15}).
 * </ul>
 *
 * <p><b>O que não está aqui, de propósito.</b> Quem pode criar, suspender ou reativar uma
 * organização, e o que a suspensão bloqueia, é dos casos de uso das capacidades de organização
 * (criação, administração) e da autorização. Membros, planos e data de criação não fazem parte
 * deste aggregate: as memberships são um aggregate próprio, o plano é de {@code entitlements}, e a
 * data de criação é definida pelo banco, onde quem chama não pode informá-la.
 *
 * <p>A igualdade é a identidade: duas instâncias com o mesmo {@link TenantId} são a mesma
 * organização, possivelmente lidas em versões diferentes.
 */
public final class Organization {

  private final TenantId id;
  private OrganizationName name;
  private final OrganizationSlug slug;
  private OrganizationStatus status;
  private final long version;

  private Organization(
      TenantId id,
      OrganizationName name,
      OrganizationSlug slug,
      OrganizationStatus status,
      long version) {
    this.id = Objects.requireNonNull(id, "id");
    this.name = Objects.requireNonNull(name, "name");
    this.slug = Objects.requireNonNull(slug, "slug");
    this.status = Objects.requireNonNull(status, "status");
    if (version < 0) {
      throw new IllegalArgumentException("The version of an organization is never negative");
    }
    this.version = version;
  }

  /**
   * Uma organização nova: ativa, versão 0. O identificador é escolhido por quem chama (um {@link
   * TenantId} novo) porque a transação de tenant que grava a organização tem de estar ligada a ele
   * antes de a linha existir.
   */
  public static Organization create(TenantId id, OrganizationName name, OrganizationSlug slug) {
    return new Organization(id, name, slug, OrganizationStatus.ACTIVE, 0L);
  }

  /**
   * Uma organização lida do banco, exatamente como gravada. Só os adaptadores de persistência o
   * chamam; ele valida os nulos e a versão e confia o resto aos objetos de valor e às constraints
   * da tabela.
   */
  public static Organization restore(
      TenantId id,
      OrganizationName name,
      OrganizationSlug slug,
      OrganizationStatus status,
      long version) {
    return new Organization(id, name, slug, status, version);
  }

  /**
   * Para a organização como um todo. A regra (uma mudança para a situação atual é recusada) é a
   * mesma que a rotina de ciclo de vida aplica no banco (ORG-04): a aplicação não tem como gravar a
   * situação, então é a rotina que roda em produção, e este método diz a regra de domínio que ela
   * repete.
   *
   * @throws InvalidOrganizationStatusTransitionException se já está suspensa
   */
  public void suspend() {
    transitionTo(OrganizationStatus.SUSPENDED);
  }

  /**
   * Deixa uma organização suspensa operar de novo.
   *
   * @throws InvalidOrganizationStatusTransitionException se já está ativa
   */
  public void reactivate() {
    transitionTo(OrganizationStatus.ACTIVE);
  }

  /**
   * Dá à organização outro nome de exibição.
   *
   * @return {@code false} quando o nome já é {@code newName}: nada muda, então não há o que gravar
   *     nem auditar
   * @throws OrganizationNotActiveException se a organização está suspensa
   * @throws NullPointerException se {@code newName} é nulo
   */
  public boolean rename(OrganizationName newName) {
    Objects.requireNonNull(newName, "newName");
    if (status != OrganizationStatus.ACTIVE) {
      throw new OrganizationNotActiveException();
    }
    if (name.equals(newName)) {
      return false;
    }
    name = newName;
    return true;
  }

  private void transitionTo(OrganizationStatus target) {
    if (status == target) {
      throw new InvalidOrganizationStatusTransitionException();
    }
    status = target;
  }

  public TenantId id() {
    return id;
  }

  public OrganizationName name() {
    return name;
  }

  public OrganizationSlug slug() {
    return slug;
  }

  public OrganizationStatus status() {
    return status;
  }

  public long version() {
    return version;
  }

  @Override
  public boolean equals(Object other) {
    return other instanceof Organization that && id.equals(that.id);
  }

  @Override
  public int hashCode() {
    return id.hashCode();
  }

  /** Só identificador e situação: o nome e o slug são dados do cliente e ficam fora dos logs. */
  @Override
  public String toString() {
    return "Organization[id=" + id + ", status=" + status + ", version=" + version + "]";
  }
}

package com.guilhermedosantoss.nexus.testsupport;

import java.util.Set;

/**
 * A única tabela do schema da aplicação cuja chave na Row-Level Security é o próprio {@code id}: a
 * tabela de organizações, que são os tenants ({@code ORG-01}).
 *
 * <p>Por que uma declaração nominal: a raiz das organizações não pode ter uma coluna {@code
 * tenant_id} (uma linha levaria o próprio identificador duas vezes, e os dois poderiam divergir),
 * então a regra geral de {@link TenantIsolationCatalog} a chamaria de tabela global não declarada.
 * Declará-la global seria errado e perigoso: tabelas globais são conferidas com a própria
 * declaração, e a política canônica da organização nunca seria exigida. Em vez disso, exatamente
 * uma tabela, citada aqui, responde à regra da raiz: a política canônica aplicada a {@code id}, uma
 * chave primária que é exatamente {@code (id uuid)} e precisamente os privilégios de runtime
 * listados. Qualquer outra tabela com a mesma forma continua relatada como global não declarada,
 * então a exceção não pode ser reaproveitada por acidente.
 *
 * @param table nome da tabela raiz das organizações
 * @param runtimeGrants todo privilégio que a role de runtime pode ter, como {@code PRIVILEGE} numa
 *     concessão na tabela inteira ou {@code PRIVILEGE(column)} numa por coluna; qualquer outra
 *     coisa é relatada
 */
public record TenantRootDeclaration(String table, Set<String> runtimeGrants) {

  /**
   * A raiz das organizações da aplicação. Ampliar as concessões de runtime é uma decisão de
   * segurança, revisada com a mudança que precisa dela. A configuração da organização ({@code
   * ORG-03}) acrescentou {@code UPDATE(name)} e {@code UPDATE(version)}: o nome é a única
   * configuração, e a versão anda a cada mudança; slug, situação e instante da criação continuam
   * sem escrita.
   */
  public static final TenantRootDeclaration APPLICATION =
      new TenantRootDeclaration(
          "tenants",
          Set.of(
              "SELECT",
              "INSERT(id)",
              "INSERT(slug)",
              "INSERT(name)",
              "UPDATE(name)",
              "UPDATE(version)"));

  /** Para schemas que não têm raiz das organizações, como a maioria dos exemplos. */
  public static final TenantRootDeclaration NONE = new TenantRootDeclaration("", Set.of());

  public TenantRootDeclaration {
    runtimeGrants = Set.copyOf(runtimeGrants);
  }

  boolean declares(String relation) {
    return !table.isEmpty() && table.equals(relation);
  }

  boolean isDeclared() {
    return !table.isEmpty();
  }
}

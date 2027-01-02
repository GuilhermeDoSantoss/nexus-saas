package com.guilhermedosantoss.nexus.projects.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.projects.application.dto.ProjectReadScope;

/**
 * A visibilidade dos projetos em SQL, num lugar só, para todo comando que lê mais de um projeto: a
 * lista ({@code PRJ-02}) e os indicadores do resumo ({@code WEB-05}). Os dois usam o mesmo texto,
 * então um número nunca pode contar um projeto que a lista esconderia.
 *
 * <p>O próprio alcance é decidido pela aplicação, a partir da matriz de permissões; esta classe só
 * o traduz e não conhece papel nenhum.
 */
final class ReadableProjects {

  /**
   * Limita os projetos do apelido {@code p} àqueles de que o membro {@code :reader} participa, pela
   * chave primária {@code (tenant_id, project_id, identity_id)} ou pelo índice por identidade.
   * Começa com um espaço: os fragmentos são concatenados uns aos outros.
   */
  private static final String ASSIGNED_TO_READER =
      " and exists (select 1 from public.project_members pm"
          + " where pm.tenant_id = p.tenant_id"
          + " and pm.project_id = p.id"
          + " and pm.identity_id = :reader)";

  private ReadableProjects() {}

  /**
   * O predicado de {@code scope}, para acrescentar a uma condição sobre {@code public.projects p}.
   * Só nomeia o parâmetro {@code :reader} em {@link ProjectReadScope#ASSIGNED}.
   */
  static String predicate(ProjectReadScope scope) {
    return switch (scope) {
      case ORGANIZATION -> "";
      case ASSIGNED -> ASSIGNED_TO_READER;
    };
  }
}

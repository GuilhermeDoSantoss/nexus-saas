package com.guilhermedosantoss.nexus.organizations.application.port;

import com.guilhermedosantoss.nexus.organizations.application.dto.MyOrganization;
import java.util.List;

/**
 * As organizações em que um principal autenticado tem membership ativa ({@code ORG-03}, UC-ORG-02),
 * lidas antes de existir um contexto de tenant.
 *
 * <p>Atravessar organizações só é permitido pela função de consulta restrita {@code
 * lookup.organizations_of_principal} (ADR-013): a role de runtime não pode ler {@code tenants} nem
 * {@code memberships} fora da organização de uma transação. Um comando responde por todas as
 * organizações de uma vez, então o custo não cresce com uma consulta por organização.
 */
public interface OrganizationsOfPrincipalLookup {

  /**
   * As memberships ativas de exatamente este principal, com nome, slug e situação da organização,
   * na ordem do slug; vazio para um principal sem memberships. Memberships revogadas nunca são
   * devolvidas.
   *
   * @param issuer o emissor do principal autenticado, como validado na entrada
   * @param subject o subject do principal autenticado, como validado na entrada
   */
  List<MyOrganization> organizationsOf(String issuer, String subject);
}

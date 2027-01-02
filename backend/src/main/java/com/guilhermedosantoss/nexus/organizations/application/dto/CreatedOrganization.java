package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Objects;

/**
 * O resultado de uma criação, idêntico na primeira execução e em toda repetição dela.
 *
 * <p>É montado do identificador da organização e do nome e do slug normalizados da requisição,
 * nunca por uma nova leitura da organização: uma repetição não pode abri-la fora do resolvedor de
 * acesso, e a impressão digital da requisição já prova que a repetição pediu o mesmo nome e o mesmo
 * slug.
 *
 * @param id o identificador da organização
 * @param name o nome normalizado
 * @param slug o slug normalizado
 * @param replayed se esta é a resposta a uma requisição repetida (só para os logs; a resposta HTTP
 *     é a mesma)
 */
public record CreatedOrganization(TenantId id, String name, String slug, boolean replayed) {

  public CreatedOrganization {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(name, "name");
    Objects.requireNonNull(slug, "slug");
  }
}

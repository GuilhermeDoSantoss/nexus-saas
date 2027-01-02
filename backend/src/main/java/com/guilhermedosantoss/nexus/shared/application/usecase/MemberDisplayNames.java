package com.guilhermedosantoss.nexus.shared.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Collection;
import java.util.Map;

/**
 * Os nomes de exibição atuais dos membros de uma organização, para os módulos que mostram quem fez
 * algo sem serem donos das identidades (AUD-03, decisão D5). Quem o implementa é {@code
 * organizations}; o contrato vive em {@code shared} porque {@code organizations} já depende de
 * {@code audit} para registrar os eventos dele, e a dependência inversa formaria um ciclo.
 *
 * <p>Responde de uma vez por uma página inteira, nunca com uma chamada por linha. Só os membros
 * ativos que têm nome são respondidos; qualquer outro (um membro que saiu, uma identidade que nunca
 * definiu nome) simplesmente não está no resultado, e quem chama mostra o identificador dele. São
 * os nomes como estão agora, não como eram quando algo aconteceu: nenhum nome histórico é guardado.
 *
 * <p>Tem de rodar dentro da transação de tenant de quem chama, para {@code tenantId}.
 */
public interface MemberDisplayNames {

  /**
   * @param tenantId a organização da transação atual
   * @param identities as identidades a nomear; repetidas não fazem mal
   * @return os nomes encontrados, por identidade; nunca {@code null}
   */
  Map<IdentityId, String> currentNamesOf(TenantId tenantId, Collection<IdentityId> identities);
}

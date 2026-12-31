package com.guilhermedosantoss.nexus.projects.application.dto;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditActorKind;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Um acontecimento do histórico de um projeto (PRJ-06): o quê, quando, quem fez e, quando alguém
 * entrou ou saiu do projeto, quem foi.
 *
 * <p>Nada aqui é texto livre. A trilha guarda que o nome ou a descrição mudou, e não os valores
 * antigo e novo: ela é imutável, e um dado pessoal escrito nela nunca poderia ser removido.
 *
 * @param id o evento, que também desempata dois do mesmo instante
 * @param occurredAt quando aconteceu, na hora do banco
 * @param action a ação do catálogo da auditoria, como {@code project.created}
 * @param actorKind que tipo de autor fez
 * @param actor quem fez; presente exatamente quando o autor é uma identidade
 * @param member quem entrou ou saiu; presente só nas duas ações de participação
 */
public record ProjectHistoryEntry(
    UUID id,
    Instant occurredAt,
    String action,
    AuditActorKind actorKind,
    Optional<Person> actor,
    Optional<Person> member) {

  public ProjectHistoryEntry {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(occurredAt, "occurredAt");
    Objects.requireNonNull(action, "action");
    Objects.requireNonNull(actorKind, "actorKind");
    Objects.requireNonNull(actor, "actor");
    Objects.requireNonNull(member, "member");
  }

  /**
   * Uma pessoa citada no histórico.
   *
   * @param identityId a identidade, que nunca muda e nunca é apagada
   * @param currentName o nome <b>de agora</b>; vazio para quem saiu da organização ou nunca teve
   *     nome. Nome histórico não existe em lugar nenhum (decisão D5)
   */
  public record Person(IdentityId identityId, Optional<String> currentName) {

    public Person {
      Objects.requireNonNull(identityId, "identityId");
      Objects.requireNonNull(currentName, "currentName");
    }
  }
}

package com.guilhermedosantoss.nexus.projects.domain.project;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * O identificador de um projeto, gerado pelo servidor como um UUID aleatório, versão 4, e nunca
 * recebido de um cliente. A constraint {@code projects_id_is_uuid_v4} confere a versão de novo.
 *
 * @param value o UUID
 */
public record ProjectId(UUID value) {

  public ProjectId {
    Objects.requireNonNull(value, "value");
    if (value.version() != 4) {
      throw new IllegalArgumentException("A project identifier is a UUID version 4");
    }
  }

  /**
   * O identificador que {@code text} nomeia, quando é um que esta API poderia ter emitido: um UUID
   * versão 4 canônico, em minúsculas. Qualquer outra coisa não nomeia projeto nenhum, e quem chama
   * responde como a um projeto que não existe, em vez de a uma requisição malformada.
   */
  public static Optional<ProjectId> parse(String text) {
    if (text == null) {
      return Optional.empty();
    }
    try {
      UUID value = UUID.fromString(text);
      // UUID.fromString aceita grupos encurtados e maiúsculas; só a forma canônica é nossa.
      return value.version() == 4 && value.toString().equals(text)
          ? Optional.of(new ProjectId(value))
          : Optional.empty();
    } catch (IllegalArgumentException notAUuid) {
      return Optional.empty();
    }
  }

  /** Um identificador novo e aleatório. */
  public static ProjectId generate() {
    return new ProjectId(UUID.randomUUID());
  }

  @Override
  public String toString() {
    return value.toString();
  }
}

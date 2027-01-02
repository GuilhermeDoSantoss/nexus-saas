package com.guilhermedosantoss.nexus.projects.domain.task;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * O identificador de uma tarefa, gerado pelo servidor como um UUID aleatório, versão 4, e nunca
 * recebido de um cliente. A constraint {@code tasks_id_is_uuid_v4} confere a versão de novo.
 *
 * @param value o UUID
 */
public record TaskId(UUID value) {

  public TaskId {
    Objects.requireNonNull(value, "value");
    if (value.version() != 4) {
      throw new IllegalArgumentException("A task identifier is a UUID version 4");
    }
  }

  /**
   * O identificador que {@code text} nomeia, quando é um que esta API poderia ter emitido: um UUID
   * versão 4 canônico, em minúsculas. Qualquer outra coisa não nomeia tarefa nenhuma, e quem chama
   * responde como a uma tarefa que não existe.
   */
  public static Optional<TaskId> parse(String text) {
    if (text == null) {
      return Optional.empty();
    }
    try {
      UUID value = UUID.fromString(text);
      // UUID.fromString aceita grupos encurtados e maiúsculas; só a forma canônica é nossa.
      return value.version() == 4 && value.toString().equals(text)
          ? Optional.of(new TaskId(value))
          : Optional.empty();
    } catch (IllegalArgumentException notAUuid) {
      return Optional.empty();
    }
  }

  /** Um identificador novo e aleatório. */
  public static TaskId generate() {
    return new TaskId(UUID.randomUUID());
  }

  @Override
  public String toString() {
    return value.toString();
  }
}

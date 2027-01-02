package com.guilhermedosantoss.nexus.projects.domain.task;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * A situação de uma tarefa e as transições entre situações, decididas em 2026-12-25 ({@code
 * GOV-05}). Uma tarefa nasce {@link #TODO}. O progresso de uma tarefa é a situação dela: nenhum
 * requisito aprovado tem outro campo de progresso.
 *
 * <pre>
 * TODO        → IN_PROGRESS, CANCELED
 * IN_PROGRESS → TODO, BLOCKED, DONE, CANCELED
 * BLOCKED     → IN_PROGRESS, DONE, CANCELED
 * DONE        → IN_PROGRESS            (reabertura, a única saída de DONE)
 * CANCELED    → (final)
 * </pre>
 *
 * <p>A tabela é a única fonte da regra; o banco só guarda os nomes (constraint {@code
 * tasks_status_valid}). Mudá-la muda o que todo papel pode fazer, então um teste dos 25 pares a
 * fixa.
 */
public enum TaskStatus {
  TODO,
  IN_PROGRESS,
  BLOCKED,
  DONE,
  CANCELED;

  private static final Map<TaskStatus, Set<TaskStatus>> NEXT = new EnumMap<>(TaskStatus.class);

  static {
    NEXT.put(TODO, EnumSet.of(IN_PROGRESS, CANCELED));
    NEXT.put(IN_PROGRESS, EnumSet.of(TODO, BLOCKED, DONE, CANCELED));
    NEXT.put(BLOCKED, EnumSet.of(IN_PROGRESS, DONE, CANCELED));
    NEXT.put(DONE, EnumSet.of(IN_PROGRESS));
    NEXT.put(CANCELED, EnumSet.noneOf(TaskStatus.class));
  }

  /**
   * Se uma tarefa nesta situação pode passar a {@code next}. Ficar na mesma situação não é uma
   * transição e nunca é permitido aqui; quem chama trata isso como mudança nenhuma.
   */
  public boolean allowsTransitionTo(TaskStatus next) {
    return NEXT.get(this).contains(next);
  }

  /**
   * Se o trabalho numa tarefa nesta situação ainda está aberto: {@link #TODO}, {@link #IN_PROGRESS}
   * e {@link #BLOCKED}. Um membro que não pode mais ser responsável por tarefas só deixa as
   * abertas; uma tarefa concluída ou cancelada mantém quem a fez (TSK-03).
   */
  public boolean isOpen() {
    return this == TODO || this == IN_PROGRESS || this == BLOCKED;
  }

  /** Se nenhuma transição sai desta situação. */
  public boolean isTerminal() {
    return NEXT.get(this).isEmpty();
  }
}

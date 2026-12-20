package io.github.guilhermedosantoss.nexus.shared.application.usecase;

/**
 * Inbound port for a use case that receives an input and produces no output (a command).
 *
 * @param <IN> immutable input record
 * @see UseCase
 */
@FunctionalInterface
public interface UnitUseCase<IN> {

  void execute(IN input);
}

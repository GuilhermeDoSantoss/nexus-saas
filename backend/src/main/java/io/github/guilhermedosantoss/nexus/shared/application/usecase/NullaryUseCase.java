package io.github.guilhermedosantoss.nexus.shared.application.usecase;

/**
 * Inbound port for a use case that needs no input and produces an output.
 *
 * @param <OUT> immutable output record
 * @see UseCase
 */
@FunctionalInterface
public interface NullaryUseCase<OUT> {

  OUT execute();
}

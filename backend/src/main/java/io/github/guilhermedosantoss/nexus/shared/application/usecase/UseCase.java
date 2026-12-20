package io.github.guilhermedosantoss.nexus.shared.application.usecase;

/**
 * Inbound port for a use case that receives an input and produces an output.
 *
 * <p>One use case models one user intention and has exactly one responsibility. The interface lives
 * in {@code application.usecase} of the owning module and is the only way other modules and
 * adapters may trigger that behaviour; the implementation is named {@code Default*}.
 *
 * @param <IN> immutable input record, already carrying the resolved tenant context when the use
 *     case is tenant-scoped
 * @param <OUT> immutable output record; never a transport DTO or a persistence row
 */
@FunctionalInterface
public interface UseCase<IN, OUT> {

  OUT execute(IN input);
}

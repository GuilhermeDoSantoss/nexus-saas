package com.guilhermedosantoss.nexus.shared.application.usecase;

/**
 * Porta de entrada de um caso de uso que recebe uma entrada e produz uma saída.
 *
 * <p>Um caso de uso modela uma intenção do usuário e tem exatamente uma responsabilidade. A
 * interface vive em {@code application.usecase} do módulo dono e é o único jeito de outros módulos
 * e os adaptadores provocarem esse comportamento; a implementação se chama {@code Default*}.
 *
 * @param <IN> record imutável de entrada, que já leva o contexto de tenant resolvido quando o caso
 *     de uso é restrito a uma organização
 * @param <OUT> record imutável de saída; nunca um DTO de transporte nem uma linha do banco
 */
@FunctionalInterface
public interface UseCase<IN, OUT> {

  OUT execute(IN input);
}

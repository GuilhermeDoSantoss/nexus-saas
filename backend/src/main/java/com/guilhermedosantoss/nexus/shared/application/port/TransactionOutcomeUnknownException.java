package com.guilhermedosantoss.nexus.shared.application.port;

/**
 * O trabalho terminou, a confirmação da transação foi pedida ao banco, e não se sabe se ela
 * aconteceu: a conexão caiu, ou a resposta não chegou a tempo (R-19).
 *
 * <p>É a única falha de uma transação de escrita em que a gravação pode existir. As outras são
 * provas de que nada foi gravado: o trabalho falhou antes do {@code COMMIT}, ou o banco respondeu
 * que o recusou. Por isso ela tem um tipo próprio: quem responde ao cliente não pode dizer que nada
 * mudou, nem sugerir a repetição como se fosse a primeira vez.
 *
 * <p><strong>O que fazer com ela.</strong> Deixar chegar à borda HTTP, que a responde com um código
 * próprio. Nunca repetir o trabalho automaticamente: sem uma chave de idempotência ou uma versão
 * que o banco confira, a repetição pode gravar a mesma coisa duas vezes. Um caso de uso só a
 * captura para dizer algo mais exato e que também não negue a gravação, como faz a compra depois de
 * falar com o provedor.
 *
 * <p>Não estende {@code NexusException} de propósito: aquela hierarquia é a das recusas, em que o
 * módulo sabe o que aconteceu e por quê.
 */
public final class TransactionOutcomeUnknownException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  /**
   * Cria a falha.
   *
   * @param cause o que o gerenciador de transações entregou; vai só para o log. Quando a conexão
   *     cai, costuma ser a falha do rollback que ele tentou em seguida, e a do próprio {@code
   *     COMMIT} é registrada por ele antes, com o mesmo identificador de correlação
   */
  public TransactionOutcomeUnknownException(Throwable cause) {
    super("The database did not confirm whether the transaction was committed", cause);
  }
}

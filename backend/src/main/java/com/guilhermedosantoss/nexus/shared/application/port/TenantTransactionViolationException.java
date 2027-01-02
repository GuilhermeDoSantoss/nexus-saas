package com.guilhermedosantoss.nexus.shared.application.port;

/**
 * A fronteira da transação de tenant foi usada de um jeito que poderia misturar organizações ou
 * rodar código restrito a uma organização sem nenhuma.
 *
 * <p>Sempre indica um defeito do código, nunca um erro do cliente, e por isso não estende a
 * hierarquia publicada de falhas: a borda HTTP a comunica como erro inesperado e mantém a mensagem,
 * que pode citar identificadores de organização, só no log.
 *
 * <p>Não a capture para continuar. Quando é lançada dentro de uma transação ativa, essa transação
 * já foi marcada para ser desfeita.
 */
public final class TenantTransactionViolationException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  /**
   * Cria a falha.
   *
   * @param message texto de diagnóstico para o log; nunca é mostrado a quem chama a API
   */
  public TenantTransactionViolationException(String message) {
    super(message);
  }
}

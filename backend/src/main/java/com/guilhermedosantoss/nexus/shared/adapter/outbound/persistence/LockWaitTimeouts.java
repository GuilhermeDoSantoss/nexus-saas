package com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence;

import java.sql.SQLException;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataAccessException;

/**
 * Classifica como passageira a espera por lock que o {@code lock_timeout} da transação interrompeu.
 *
 * <p>O PostgreSQL a comunica com o SQLSTATE {@code 55P03}, que o tradutor de exceções JDBC do
 * Spring não classifica. Sem isto, ela chegaria à borda HTTP como falha desconhecida ({@code 500});
 * como {@link CannotAcquireLockException}, a resposta é {@code 503}: a transação foi desfeita sem
 * mudar nada, e a mesma requisição pode dar certo depois. É usada por todo adaptador que limita uma
 * espera por lock (administração de membros, reserva da quota de projetos), para a classificação
 * ter um lugar só.
 */
public final class LockWaitTimeouts {

  /** SQLSTATE de uma espera por lock interrompida por {@code lock_timeout}. */
  static final String LOCK_NOT_AVAILABLE = "55P03";

  private LockWaitTimeouts() {}

  /**
   * A falha como {@link CannotAcquireLockException} quando uma das causas é uma espera por lock
   * interrompida, ou a própria falha, sem mudança, nos demais casos.
   *
   * @param failure o que o comando lançou
   * @param held o que o comando esperava, para o log; nunca um dado da requisição
   */
  public static DataAccessException asTransient(DataAccessException failure, String held) {
    for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
      if (cause instanceof SQLException sql && LOCK_NOT_AVAILABLE.equals(sql.getSQLState())) {
        return new CannotAcquireLockException(held + " held by another transaction", failure);
      }
    }
    return failure;
  }
}

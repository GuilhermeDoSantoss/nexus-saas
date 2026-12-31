package com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence;

import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Executa uma ação depois que a transação corrente foi gravada, e nunca se ela for desfeita
 * (OBS-02).
 *
 * <p>Serve aos efeitos que precisam descrever o que aconteceu de verdade, como uma métrica de
 * negócio contada quando uma operação auditada dá certo: contada dentro da transação, um rollback
 * deixaria a métrica afirmando uma operação que não existe. Fica aqui porque as transações só são
 * demarcadas neste pacote (as regras de arquitetura garantem isso), e nenhum outro módulo toca na
 * API de transações para conseguir o mesmo efeito.
 *
 * <p>Fora de uma transação gerenciada pela aplicação (nada a esperar), a ação <em>não</em> executa:
 * quem esperava uma transação e não a tem contaria um trabalho que ainda pode ser desfeito por um
 * escopo externo. Os adaptadores que usam esta classe já exigem uma transação de tenant ativa antes
 * de gravar. A ação executa na thread que confirmou, depois do commit da conexão, e precisa ser
 * rápida.
 *
 * <p><strong>Uma ação que falha não muda a resposta.</strong> A gravação já está confirmada, e o
 * Spring entregaria a exceção a quem chamou, que diria à pessoa que a operação falhou, ou que não
 * sabe se ela aconteceu (R-19). Por isso a falha é capturada e registrada aqui, seja qual for,
 * inclusive um {@link Error}: perde-se uma contagem, não a verdade sobre o que foi gravado.
 */
public final class AfterCommit {

  private static final Logger LOG = LoggerFactory.getLogger(AfterCommit.class);

  private AfterCommit() {}

  /**
   * Agenda {@code action} para depois do commit da transação corrente.
   *
   * @return se a ação foi agendada ({@code false} quando não há transação ativa)
   */
  public static boolean run(Runnable action) {
    Objects.requireNonNull(action, "action");
    if (!TransactionSynchronizationManager.isSynchronizationActive()) {
      return false;
    }
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCommit() {
            try {
              action.run();
            } catch (RuntimeException | Error failure) {
              LOG.error(
                  "An action scheduled for after the commit failed; the data is saved", failure);
            }
          }
        });
    return true;
  }
}

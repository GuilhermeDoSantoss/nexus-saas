package com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence;

import java.util.Objects;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Recusa seguir adiante com uma transação aberta: é o que toda chamada a um serviço externo
 * pergunta primeiro ({@code PAY-04}, ADR-007).
 *
 * <p>Um serviço externo responde quando pode. Chamado dentro de uma transação, ele prenderia uma
 * conexão e todos os locks dela pelo tempo que levasse, e algumas respostas lentas parariam todas
 * as organizações. Os casos de uso são escritos para isso não acontecer, mas uma transação de
 * tenant recebe em silêncio o que quer que rode dentro dela: um chamador novo que abrisse uma em
 * volta de um caso de uso desses traria o problema de volta sem nenhum sinal. Isto o faz falhar na
 * primeira vez que rodar.
 *
 * <p>Fica aqui porque só este pacote toca a API de transações, como {@link AfterCommit}.
 */
public final class NoOpenTransaction {

  private NoOpenTransaction() {}

  /**
   * @param call o que está para ser feito, para a mensagem da falha
   * @throws IllegalStateException se há uma transação aberta nesta thread. É um defeito de quem
   *     chama, nunca uma falha passageira
   */
  public static void requireFor(String call) {
    Objects.requireNonNull(call, "call");
    if (TransactionSynchronizationManager.isActualTransactionActive()) {
      throw new IllegalStateException("A transaction is open and " + call + " can take seconds");
    }
  }
}

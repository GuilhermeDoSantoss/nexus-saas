package com.guilhermedosantoss.nexus.payments.domain.payment;

import java.util.Objects;

/**
 * O que o dinheiro recebido faz com um pagamento ({@link Payment#settle}). É um conjunto fechado,
 * para quem escolhe entre as respostas e esquece uma não compilar. Vale para um pagamento que já
 * ouviu o provedor; antes disso, a quitação é recusada.
 *
 * <p>Um segundo <em>pagamento</em>, pago com o plano já em vigor, não é uma das respostas: aquela
 * cobrança está em ordem e é confirmada. Se já existe um período é {@code entitlements} que sabe,
 * quando ele está para ser criado ({@code GOV-39}); a confirmação então registra o dinheiro com
 * {@link DivergenceReason#DUPLICATE_PAYMENT}.
 */
public sealed interface Settlement {

  /**
   * O valor exato chegou para uma cobrança em aberto: o pagamento está confirmado e compra o
   * período dele.
   *
   * @param payment o pagamento, {@link PaymentStatus#CONFIRMED}
   */
  record Confirmed(Payment payment) implements Settlement {
    public Confirmed {
      Objects.requireNonNull(payment, "payment");
    }
  }

  /**
   * O pagamento já tinha sido confirmado com este dinheiro: uma notificação repetida, ou a segunda
   * de duas confirmações que rodaram ao mesmo tempo. Nada muda, e nada é ativado de novo.
   */
  record AlreadyConfirmed() implements Settlement {}

  /**
   * O dinheiro chegou e não serve à cobrança. O status fica como está e nada é ativado; o dinheiro
   * é registrado com o motivo, auditado e tratado por uma pessoa ({@code GOV-39}).
   *
   * <p>O mesmo dinheiro aparece de novo toda vez que o provedor é perguntado, e o motivo pode mudar
   * no caminho: um Pix em aberto pago com o valor errado é dinheiro atrasado depois que expira. O
   * que o identifica é o que {@link ReceivedMoney} guarda (pagamento, cobrança, valor e moeda).
   * Quem chama o registra uma vez, com o primeiro motivo, e não audita nem alerta de novo.
   *
   * @param reason por que ele não serve
   * @param received o dinheiro, que nunca é descartado
   */
  record Divergent(DivergenceReason reason, ReceivedMoney received) implements Settlement {
    public Divergent {
      Objects.requireNonNull(reason, "reason");
      Objects.requireNonNull(received, "received");
    }
  }
}

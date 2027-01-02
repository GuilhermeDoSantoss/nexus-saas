package com.guilhermedosantoss.nexus.payments.application.port;

import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.ReceivedMoney;
import java.util.Objects;

/**
 * O que o provedor mostra de uma cobrança quando é perguntado com as nossas credenciais ({@link
 * PaymentGateway#findCharge}). É sobre isto que um pagamento é decidido, e não sobre uma
 * notificação ou o navegador (ADR-007, seção 6).
 */
public sealed interface ChargeObservation {

  /**
   * O provedor conhece a cobrança e diz como ela está.
   *
   * <p>Toda resposta diz a qual pagamento nosso a cobrança pertence, como o provedor mostra, e não
   * como quem perguntou acreditava. É o que permite ligar a um pagamento uma cobrança que outra
   * pessoa ou uma notificação apontou, e o que impede a recusa de um cliente de encerrar o
   * pagamento de outro.
   */
  sealed interface Answer extends ChargeObservation {

    /** O pagamento nosso a que o provedor mostra que a cobrança pertence. */
    PaymentId payment();
  }

  /**
   * O dinheiro foi recebido. Se ele quita o pagamento é o domínio que diz, depois de comparar o
   * dono, a cobrança, o valor e a moeda.
   *
   * @param received o que o provedor mostra como recebido, e para qual pagamento nosso
   */
  record Paid(ReceivedMoney received) implements Answer {

    public Paid {
      Objects.requireNonNull(received, "received");
    }

    @Override
    public PaymentId payment() {
      return received.payment();
    }
  }

  /** Ainda não foi pago: um Pix espera quem vai pagar, ou um cartão está em análise. */
  record Pending(PaymentId payment) implements Answer {

    public Pending {
      Objects.requireNonNull(payment, "payment");
    }
  }

  /** O provedor ou o banco recusou a cobrança. */
  record Declined(PaymentId payment) implements Answer {

    public Declined {
      Objects.requireNonNull(payment, "payment");
    }
  }

  /** O provedor encerrou a cobrança sem dinheiro, que é também como um Pix não pago termina lá. */
  record Canceled(PaymentId payment) implements Answer {

    public Canceled {
      Objects.requireNonNull(payment, "payment");
    }
  }

  /**
   * Nada se soube: nenhuma resposta, uma que não pôde ser entendida, um status que esta plataforma
   * não conhece, uma cobrança que o provedor não encontra, ou uma que ele não mostra como de um
   * pagamento nosso. O pagamento fica como está; uma aprovação nunca é presumida.
   */
  record Unknown() implements ChargeObservation {}
}

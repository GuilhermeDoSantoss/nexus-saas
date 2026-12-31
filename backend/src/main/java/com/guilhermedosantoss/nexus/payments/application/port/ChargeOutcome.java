package com.guilhermedosantoss.nexus.payments.application.port;

import com.guilhermedosantoss.nexus.payments.domain.payment.PixCode;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * Como terminou um pedido de cobrança, visto daqui ({@link PaymentGateway#requestCharge}).
 *
 * <p>É selado, para um jeito novo de terminar não compilar até quem chama decidir o que ele faz com
 * o pagamento. A distinção que mais importa é entre {@link NotCreated} e {@link Unknown}: o
 * primeiro prova que não existe cobrança, e libera a organização para tentar de novo; o segundo é
 * uma dúvida, e uma dúvida sobre dinheiro nunca libera.
 *
 * <p>Nenhum deles diz que a cobrança foi paga. Um cartão aprovado na hora é {@link InProgress}: a
 * confirmação só vem de perguntar ao provedor sobre a cobrança depois ({@link
 * PaymentGateway#findCharge}), com o valor na mão.
 */
public sealed interface ChargeOutcome {

  /**
   * Como o provedor chama a cobrança, quando a resposta diz. É a única coisa com que se pode
   * perguntar a ele sobre ela, então nenhuma resposta que a traga pode perdê-la.
   */
  default Optional<ProviderReference> chargeReference() {
    return switch (this) {
      case AwaitingPayer waiting -> Optional.of(waiting.reference());
      case InProgress progress -> Optional.of(progress.reference());
      case Declined declined -> declined.reference();
      case NotCreated none -> Optional.empty();
      case Unknown doubt -> Optional.empty();
    };
  }

  /**
   * O Pix existe no provedor e espera quem vai pagar.
   *
   * @param reference a cobrança, como o provedor a chama
   * @param code o texto com que se paga
   * @param deadline até quando o provedor o aceita, o que pode ser diferente do que foi pedido
   */
  record AwaitingPayer(ProviderReference reference, PixCode code, Instant deadline)
      implements ChargeOutcome {

    public AwaitingPayer {
      Objects.requireNonNull(reference, "reference");
      Objects.requireNonNull(code, "code");
      Objects.requireNonNull(deadline, "deadline");
    }
  }

  /**
   * O provedor tem a cobrança, e o resultado ainda precisa ser conferido: um cartão, em análise ou
   * já aprovado, ou um status que esta plataforma não conhece.
   *
   * @param reference a cobrança, como o provedor a chama
   */
  record InProgress(ProviderReference reference) implements ChargeOutcome {

    public InProgress {
      Objects.requireNonNull(reference, "reference");
    }
  }

  /**
   * O provedor ou o banco recusou. Nada foi cobrado.
   *
   * @param reference a cobrança recusada, quando o provedor criou uma para recusá-la
   */
  record Declined(Optional<ProviderReference> reference) implements ChargeOutcome {

    public Declined {
      Objects.requireNonNull(reference, "reference");
    }
  }

  /**
   * Está provado que o provedor não criou cobrança: o pedido nem saiu, ou foi recusado antes de ser
   * processado. Nunca é usado para um palpite: veja {@link Unknown}.
   */
  record NotCreated() implements ChargeOutcome {}

  /**
   * Ninguém aqui sabe se a cobrança existe: a resposta não veio a tempo, se perdeu ou não pôde ser
   * entendida. Ela pode ter sido criada, e um cartão pode até ter sido cobrado.
   */
  record Unknown() implements ChargeOutcome {}
}

package com.guilhermedosantoss.nexus.payments.domain.payment;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * O que o Nexus concluiu sobre uma cobrança, e as transições entre as conclusões ({@code GOV-05}).
 * Um pagamento nasce {@link #CREATED}, antes de o provedor ser chamado.
 *
 * <pre>
 * CREATED          → AWAITING_PAYMENT, PROCESSING, DECLINED, CANCELED
 * AWAITING_PAYMENT → PROCESSING, CONFIRMED, DECLINED, EXPIRED, CANCELED
 * PROCESSING       → AWAITING_PAYMENT, CONFIRMED, DECLINED, EXPIRED, CANCELED
 * CONFIRMED, DECLINED, EXPIRED, CANCELED → (terminal)
 * </pre>
 *
 * <p>Duas ausências são de propósito. Não existe {@code CREATED → CONFIRMED}: até um cartão
 * aprovado na própria resposta que criou a cobrança passa por {@link #PROCESSING} e pela
 * conferência do que o provedor mostra, então há um só caminho para um pagamento confirmado. Não
 * existe {@code CREATED → EXPIRED}: um pagamento que nunca teve resposta do provedor tem resultado
 * desconhecido, e diz isso ({@link #PROCESSING}) antes que um prazo possa encerrá-lo.
 *
 * <p>A tabela é a única fonte da regra; os nomes são os que a API e o banco usam. Mudá-la muda
 * quando uma organização recebe o que pagou, por isso ela é fixada por um teste dos 49 pares.
 */
public enum PaymentStatus {
  /** Registrado aqui; o provedor ainda não respondeu. */
  CREATED,
  /** Um Pix que existe no provedor e que ninguém pagou ainda. */
  AWAITING_PAYMENT,
  /** O resultado não é conhecido: o provedor ainda trabalha nele, ou a resposta se perdeu. */
  PROCESSING,
  /** O provedor foi consultado e mostrou o valor exato como recebido. É o único que compra algo. */
  CONFIRMED,
  /** Recusado pelo provedor ou pelo banco do cartão. */
  DECLINED,
  /** Um Pix cujo prazo passou sem pagamento. */
  EXPIRED,
  /**
   * Terminou sem comprar nada: cancelado no provedor antes de ser pago, comprovadamente nunca
   * criado lá, ou encerrado por um operador da plataforma que tratou um dinheiro de outro valor.
   */
  CANCELED;

  private static final Map<PaymentStatus, Set<PaymentStatus>> NEXT =
      new EnumMap<>(PaymentStatus.class);

  static {
    NEXT.put(CREATED, EnumSet.of(AWAITING_PAYMENT, PROCESSING, DECLINED, CANCELED));
    NEXT.put(AWAITING_PAYMENT, EnumSet.of(PROCESSING, CONFIRMED, DECLINED, EXPIRED, CANCELED));
    NEXT.put(PROCESSING, EnumSet.of(AWAITING_PAYMENT, CONFIRMED, DECLINED, EXPIRED, CANCELED));
    NEXT.put(CONFIRMED, EnumSet.noneOf(PaymentStatus.class));
    NEXT.put(DECLINED, EnumSet.noneOf(PaymentStatus.class));
    NEXT.put(EXPIRED, EnumSet.noneOf(PaymentStatus.class));
    NEXT.put(CANCELED, EnumSet.noneOf(PaymentStatus.class));
  }

  /**
   * Se um pagamento neste estado pode passar para {@code next}. Ficar no mesmo estado não é uma
   * transição e nunca é permitido aqui; quem chama trata isso como ausência de mudança.
   */
  public boolean allowsTransitionTo(PaymentStatus next) {
    return NEXT.get(this).contains(next);
  }

  /**
   * Se nenhuma transição sai deste estado. Enquanto um pagamento não é terminal ele é a única
   * cobrança aberta da organização, e nenhuma outra pode ser criada ao lado dele.
   */
  public boolean isTerminal() {
    return NEXT.get(this).isEmpty();
  }
}

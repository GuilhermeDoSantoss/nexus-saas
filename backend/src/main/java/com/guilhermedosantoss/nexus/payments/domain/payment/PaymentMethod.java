package com.guilhermedosantoss.nexus.payments.domain.payment;

/**
 * Os meios de pagamento que o produto aceita ({@code GOV-38}). O cartão de crédito é cobrado na
 * hora, à vista.
 */
public enum PaymentMethod {
  PIX,
  DEBIT_CARD,
  CREDIT_CARD;

  /**
   * Se a cobrança é entregue a quem vai pagar, que tem até uma validade para isso: só um Pix, cujo
   * código existe antes de alguém pagar.
   *
   * <p>Um cartão é diferente, e a diferença é o que impede uma organização de pagar duas vezes. A
   * cobrança dele é feita no momento em que é criada, então não há por quem esperar, nem validade
   * depois da qual ela certamente não foi paga. Um cartão com resultado desconhecido fica {@link
   * PaymentStatus#PROCESSING} até o provedor ser ouvido, demore o que demorar.
   */
  public boolean waitsForPayer() {
    return this == PIX;
  }

  /** Se quem compra apresenta um cartão. Numa compra por outro meio, um cartão é um engano. */
  public boolean usesCard() {
    return this == DEBIT_CARD || this == CREDIT_CARD;
  }

  /**
   * Se o banco precisa autenticar quem porta o cartão antes da cobrança, pelo 3DS ({@code PAY-09}).
   * No débito é obrigatório. O crédito à vista é cobrado sem ela.
   */
  public boolean needsCardAuthentication() {
    return this == DEBIT_CARD;
  }
}

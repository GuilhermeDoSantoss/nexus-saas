package com.guilhermedosantoss.nexus.payments.domain.payment;

/** Por que um dinheiro que chegou não quita a cobrança dele ({@code GOV-39}). */
public enum DivergenceReason {
  /**
   * A cobrança já tinha sido fechada aqui sem pagamento ({@link PaymentStatus#DECLINED}, {@link
   * PaymentStatus#EXPIRED} ou {@link PaymentStatus#CANCELED}): por exemplo, um Pix pago depois de a
   * organização trocá-lo por um cartão. Ativar um período que ninguém mais espera poderia dar de
   * graça, ou cobrar duas vezes, os mesmos dias.
   */
  LATE_PAYMENT,
  /** O valor ou a moeda recebida não é a cobrada, para menos ou para mais. */
  AMOUNT_MISMATCH,
  /**
   * O provedor fez uma segunda cobrança para o mesmo pagamento, e este dinheiro é da que o
   * pagamento não acompanha. A criação é repetida com a mesma chave de idempotência quando a
   * resposta dela se perde, e ainda não está provado que o provedor nunca faz duas (ADR-007, seção
   * 3).
   */
  ANOTHER_CHARGE,
  /**
   * A cobrança está em ordem e é confirmada, mas a organização já tinha um período pago em vigor.
   * {@link Payment#settle} nunca responde isto, porque um pagamento não conhece o plano: o motivo é
   * dado pela confirmação, quando nenhum período pôde começar.
   */
  DUPLICATE_PAYMENT
}

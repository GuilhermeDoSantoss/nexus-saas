package com.guilhermedosantoss.nexus.payments.application.dto;

/** O que mudou aqui ao perguntar ao provedor sobre um pagamento ({@code PAY-04}). */
public enum ConfirmationOutcome {
  /** O pagamento está confirmado, e o período PRO que ele comprou começou. */
  ACTIVATED,
  /**
   * O pagamento está confirmado e não comprou nada: a organização já tinha um período em vigor. O
   * dinheiro é registrado como divergência e precisa voltar ({@code GOV-39}).
   */
  CONFIRMED_WITHOUT_PERIOD,
  /** Chegou dinheiro que não quita o pagamento. Registrado agora, para uma pessoa tratar. */
  DIVERGENCE_RECORDED,
  /**
   * Nenhum dinheiro virá: o provedor o mostra, ou o prazo para pagar um Pix acabou e nada o mostra
   * pago. O pagamento terminou, e o plano fica como está.
   */
  CLOSED_UNPAID,
  /**
   * Há uma resposta, e nada novo nela: a cobrança ainda espera, ou o que o provedor mostra já
   * estava registrado.
   */
  UNCHANGED,
  /**
   * Não há resposta: o provedor não deu nenhuma, ou não há por onde perguntar, ou ele ainda está
   * decidindo uma cobrança para a qual ninguém mais olharia (uma segunda do pagamento, ou a de um
   * pagamento que já terminou). O que aconteceu com o dinheiro continua tão desconhecido quanto
   * antes, e alguém precisa perguntar de novo.
   */
  NOT_KNOWN,
  /**
   * O provedor mostra como recusado ou cancelado um pagamento que está confirmado aqui. Ou é a
   * resposta a uma pergunta antiga, ou é o dinheiro saindo, e as duas não podem ser distinguidas. O
   * pagamento e o plano não mudam; a contradição é registrada e gera um alerta até uma pessoa
   * apurar (ADR-012). Uma que já esperava por alguém é {@link #UNCHANGED}.
   */
  CONTRADICTED
}

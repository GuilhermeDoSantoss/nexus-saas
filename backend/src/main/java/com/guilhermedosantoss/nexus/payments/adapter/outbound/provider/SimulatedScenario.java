package com.guilhermedosantoss.nexus.payments.adapter.outbound.provider;

/**
 * O que o provedor simulado faz com toda cobrança que lhe pedem ({@code PAY-03}). Um cenário para o
 * ambiente inteiro, escolhido por configuração: o preço é fixado pelo catálogo, então o valor não
 * pode escolher o resultado, como faz no sandbox de um provedor de verdade.
 */
public enum SimulatedScenario {

  /** A cobrança é aceita, e aparece como paga quando alguém pergunta sobre ela. */
  APPROVED,

  /** A cobrança é recusada na hora. */
  DECLINED,

  /**
   * Ninguém paga. Um Pix espera até a validade e então é encerrado pelo provedor, que é como ele
   * expira aqui; um cartão continua em análise.
   */
  PENDING,

  /** A cobrança é aceita e depois cancelada no provedor, antes de qualquer pagamento. */
  CANCELED,

  /** O provedor responde com um status que esta plataforma não conhece. */
  UNRECOGNIZED,

  /** A resposta nunca chega, e ninguém aqui sabe se a cobrança foi criada. */
  TIMEOUT,

  /** Não se consegue falar com o provedor, então é certo que nenhuma cobrança foi criada. */
  UNAVAILABLE
}

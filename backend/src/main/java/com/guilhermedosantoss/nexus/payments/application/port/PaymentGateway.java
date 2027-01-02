package com.guilhermedosantoss.nexus.payments.application.port;

import com.guilhermedosantoss.nexus.payments.application.dto.CardAuthenticationSession;
import com.guilhermedosantoss.nexus.payments.application.dto.CardPublicKey;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentEnvironment;
import com.guilhermedosantoss.nexus.payments.domain.payment.Payer;
import com.guilhermedosantoss.nexus.payments.domain.payment.Payment;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentMethod;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import java.util.Optional;
import java.util.Set;

/**
 * O provedor de pagamento, nos termos deste produto (ADR-007, seção 1). Nada do provedor atravessa
 * esta porta: nem nome de campo, nem status, nem código de erro dele. É isso que deixa trocar por
 * configuração o provedor determinístico do laboratório e o de verdade.
 *
 * <p><b>Nunca é chamada dentro de uma transação de banco.</b> O provedor pode levar segundos, e uma
 * conexão e os locks das linhas esperariam com ele. Quem chama grava o pagamento antes, chama, e
 * guarda a resposta em outra transação.
 *
 * <p><b>Contrato de toda implementação.</b>
 *
 * <ul>
 *   <li>Ela responde em tempo limitado. O que pode dar errado no provedor é um valor do resultado,
 *       e nunca uma exceção; uma exceção é um defeito da implementação.
 *   <li>Ela mantém os dados de quem paga e do cartão em memória só durante a chamada, e nunca os
 *       registra em log ({@code GOV-19}).
 *   <li>Um status ou um corpo que ela não reconhece é desconhecido, e nunca uma aprovação nem uma
 *       recusa.
 * </ul>
 */
public interface PaymentGateway {

  /**
   * Qual provedor é este; fica gravado com o pagamento, para nenhum outro ser perguntado sobre ele.
   */
  PaymentProvider provider();

  /** O que acontece aqui com o dinheiro de uma compra, para a página poder dizê-lo a quem paga. */
  PaymentEnvironment environment();

  /**
   * Os meios pelos quais este provedor cobra neste ambiente. Uma compra por outro é recusada antes
   * de existir um pagamento; {@link #requestCharge} nunca é chamada para ela.
   */
  Set<PaymentMethod> methods();

  /**
   * Se este provedor só cobra por {@code method} com um cartão cifrado pela página ({@code
   * PAY-08}). Quando sim, uma compra nova sem ele é recusada antes de existir um pagamento, e
   * também sem a autenticação de quem o porta, nos meios que a exigem ({@link
   * PaymentMethod#needsCardAuthentication}).
   */
  boolean needsCard(PaymentMethod method);

  /**
   * Pergunta ao provedor a chave com que a página cifra um cartão. Só interessa quando algum meio
   * precisa de um ({@link #needsCard}).
   *
   * @return vazio quando ele não a informou agora, ou não tem nenhuma
   */
  Optional<CardPublicKey> cardPublicKey();

  /**
   * Abre no provedor uma sessão para a página autenticar um cartão ({@code PAY-09}). Só é chamada
   * quando ele cobra com cartão por um meio que exige isso. Não cobra nada, e abrir outra não
   * encerra a anterior.
   *
   * @return vazio quando ele não a abriu
   */
  Optional<CardAuthenticationSession> openCardAuthentication();

  /**
   * Pede ao provedor a cobrança de um pagamento que já está gravado.
   *
   * <p>O identificador do pagamento vai junto como a nossa referência, e a chave de idempotência no
   * provedor deriva dele: pedir duas vezes para o mesmo pagamento é pedir a mesma cobrança. Se uma
   * chamada sem resposta pode ser repetida, e quantas vezes, é decidido dentro da implementação,
   * porque só ela sabe o que foi provado sobre aquele provedor. <strong>Quem chama nunca repete a
   * chamada.</strong>
   *
   * @param payment o pagamento recém-criado: o que cobrar, como e até quando
   * @param payer quem paga, com o cartão cifrado se {@link #needsCard} o pede; só existe nesta
   *     requisição
   */
  ChargeOutcome requestCharge(Payment payment, Payer payer);

  /**
   * Pergunta ao provedor o que aconteceu com uma cobrança. Pode ser repetida: não muda nada lá.
   *
   * @param reference a cobrança, como este mesmo provedor a chamou
   */
  ChargeObservation findCharge(ProviderReference reference);
}

package com.guilhermedosantoss.nexus.payments.application.port;

import com.guilhermedosantoss.nexus.payments.application.dto.DuePayment;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * As cobranças que o provedor anunciou e pelas quais ainda não respondeu desde então ({@code
 * payment_notifications}, {@code PAY-05}). São o que a reconciliação ainda tem a perguntar.
 *
 * <p>Fora os dois que encontram um pagamento, todo método roda dentro de uma transação da
 * organização do pagamento, e falha fora de uma.
 */
public interface NotifiedCharges {

  /**
   * Uma cobrança à espera de resposta.
   *
   * @param charge a cobrança, como o provedor a anunciou
   * @param announcedAt a última vez em que o fez, no relógio do banco
   */
  record AnnouncedCharge(ProviderReference charge, Instant announcedAt) {

    public AnnouncedCharge {
      Objects.requireNonNull(charge, "charge");
      Objects.requireNonNull(announcedAt, "announcedAt");
    }
  }

  /**
   * O pagamento, de qualquer organização, cuja cobrança em {@code provider} é esta. Roda fora de
   * qualquer transação de organização: é assim que se descobre qual é a organização.
   */
  Optional<DuePayment> paymentOf(PaymentProvider provider, ProviderReference charge);

  /**
   * O mesmo para um pagamento que ainda não conhece a própria cobrança, pelo nosso identificador.
   * Um pagamento feito com outro provedor não é encontrado.
   */
  Optional<DuePayment> paymentOf(PaymentProvider provider, PaymentId paymentId);

  /**
   * Anota que o provedor tem algo a dizer sobre a cobrança. Uma repetição encontra a cobrança já
   * anotada e só a põe de novo à espera de resposta.
   *
   * @param most quantas cobranças de um pagamento podem estar à espera. Uma nova além disso não é
   *     gravada; a que o pagamento conhece como sua sempre é
   * @return se a cobrança está agora à espera de resposta
   */
  boolean announce(TenantId tenantId, PaymentId paymentId, ProviderReference charge, int most);

  /** As cobranças do pagamento à espera de resposta, a mais antiga primeiro. */
  List<AnnouncedCharge> unanswered(TenantId tenantId, PaymentId paymentId);

  /**
   * As cobranças da organização, de qualquer pagamento, que esperam resposta e cujo dinheiro
   * ninguém aqui consegue descartar: as que não são a que o pagamento conhece como sua, e a de um
   * pagamento que expirou. A própria cobrança de um pagamento em aberto já impede outra compra, e a
   * de um que terminou por palavra do provedor não traz mais nada. Expirar é o único fim que o
   * relógio decide, então ali o anúncio pode ser de um dinheiro que chegou tarde.
   */
  List<AnnouncedCharge> unsettled(TenantId tenantId);

  /**
   * O provedor respondeu pela cobrança. Não faz nada quando ela foi anunciada de novo depois de
   * {@code askedAt}: a resposta pode ser mais velha do que o que o provedor passou a ter para
   * dizer.
   *
   * @param askedAt um instante anterior à pergunta, no relógio do banco
   */
  void answered(TenantId tenantId, PaymentId paymentId, ProviderReference charge, Instant askedAt);
}
